package ec.stockapp.identidadacceso.equipo;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.kerneldatos.consumo.ConsumidorIdempotente;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Mantiene las copias locales del estado del negocio y de los locales a partir de eventos. Son idempotentes y
 * descartan los eventos que llegan desordenados comparando la versión del objeto.
 */
@Service
public class ServicioReferencias {

    static final String CONSUMIDOR = "identidad-acceso";

    private final JdbcClient jdbc;
    private final ConsumidorIdempotente consumidor;
    private final JsonMapper json;

    public ServicioReferencias(JdbcClient jdbc, ConsumidorIdempotente consumidor, JsonMapper json) {
        this.jdbc = jdbc;
        this.consumidor = consumidor;
        this.json = json;
    }

    /** Evento {@code NegocioEstadoCambiado}: {@code {"estado":"SUSPENDIDO"}} con el negocio en el sobre. */
    @Transactional
    public void aplicarEstadoNegocio(SobreEvento evento) {
        consumidor.procesar(CONSUMIDOR, evento.id(), () -> {
            JsonNode datos = json.readTree(evento.datos());
            jdbc.sql("""
                    INSERT INTO negocio_ref (negocio_id, estado, version_objeto) VALUES (:n, :e, :v)
                    ON CONFLICT (negocio_id) DO UPDATE SET estado = EXCLUDED.estado, version_objeto = EXCLUDED.version_objeto,
                           actualizado_en = now()
                    WHERE negocio_ref.version_objeto < EXCLUDED.version_objeto
                    """).param("n", evento.negocioId()).param("e", datos.get("estado").asString())
                    .param("v", evento.versionObjeto()).update();
        });
    }

    /** Eventos de locales: {@code {"localId":5,"activo":true}} con el negocio en el sobre. */
    @Transactional
    public void aplicarLocal(SobreEvento evento) {
        consumidor.procesar(CONSUMIDOR, evento.id(), () -> {
            JsonNode datos = json.readTree(evento.datos());
            jdbc.sql("""
                    INSERT INTO local_ref (negocio_id, local_id, activo, version_objeto) VALUES (:n, :l, :a, :v)
                    ON CONFLICT (negocio_id, local_id) DO UPDATE SET activo = EXCLUDED.activo, version_objeto = EXCLUDED.version_objeto
                    WHERE local_ref.version_objeto < EXCLUDED.version_objeto
                    """).param("n", evento.negocioId()).param("l", datos.get("localId").asLong())
                    .param("a", datos.get("activo").asBoolean()).param("v", evento.versionObjeto()).update();
        });
    }
}
