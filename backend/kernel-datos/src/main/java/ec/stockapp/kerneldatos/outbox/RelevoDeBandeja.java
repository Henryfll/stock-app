package ec.stockapp.kerneldatos.outbox;

import ec.stockapp.contratos.eventos.SobreEvento;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lee los eventos pendientes de la bandeja y los entrega al bus. Usa {@code FOR UPDATE SKIP LOCKED}, de modo que
 * varias instancias del servicio pueden correr el relevo sin duplicar trabajo. Si el bus falla, el evento sigue
 * pendiente y se reintenta; el orden global no está garantizado, por eso los consumidores usan la versión del objeto.
 */
public class RelevoDeBandeja {

    private static final Logger LOG = LoggerFactory.getLogger(RelevoDeBandeja.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate transaccion;
    private final PublicadorDeEventos publicador;
    private final int tamanoLote;

    public RelevoDeBandeja(JdbcClient jdbc, TransactionTemplate transaccion, PublicadorDeEventos publicador, int tamanoLote) {
        this.jdbc = jdbc;
        this.transaccion = transaccion;
        this.publicador = publicador;
        this.tamanoLote = tamanoLote;
    }

    /** Publica un lote de pendientes; devuelve cuántos entregó. */
    public int publicarPendientes() {
        Integer publicados = transaccion.execute(estado -> {
            List<SobreEvento> pendientes = jdbc.sql("""
                    SELECT id, tipo, version_esquema, negocio_id, version_objeto, ocurrido_en, datos::text AS datos
                    FROM evento_salida
                    WHERE publicado_en IS NULL
                    ORDER BY creado_en, id
                    LIMIT :limite
                    FOR UPDATE SKIP LOCKED
                    """)
                    .param("limite", tamanoLote)
                    .query((rs, fila) -> new SobreEvento(
                            rs.getObject("id", UUID.class),
                            rs.getString("tipo"),
                            rs.getInt("version_esquema"),
                            (Long) rs.getObject("negocio_id"),
                            rs.getTimestamp("ocurrido_en").toInstant(),
                            rs.getLong("version_objeto"),
                            rs.getString("datos")))
                    .list();
            int entregados = 0;
            for (SobreEvento evento : pendientes) {
                try {
                    publicador.publicar(evento);
                    jdbc.sql("UPDATE evento_salida SET publicado_en = :ahora WHERE id = :id")
                            .param("ahora", new Timestamp(System.currentTimeMillis()))
                            .param("id", evento.id())
                            .update();
                    entregados++;
                } catch (RuntimeException e) {
                    LOG.warn("No se pudo publicar el evento {} ({}): {}", evento.id(), evento.tipo(), e.toString());
                    jdbc.sql("UPDATE evento_salida SET intentos = intentos + 1, ultimo_error = :error WHERE id = :id")
                            .param("error", String.valueOf(e.getMessage()))
                            .param("id", evento.id())
                            .update();
                    break; // conserva el orden relativo y no martilla un bus caído
                }
            }
            return entregados;
        });
        return publicados == null ? 0 : publicados;
    }
}
