package ec.stockapp.kerneldatos.outbox;

import ec.stockapp.contratos.eventos.SobreEvento;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registra un evento en la misma transacción que el cambio de negocio que lo origina. Si la transacción
 * se revierte, el evento tampoco existe; si se confirma, el relevo lo publicará al menos una vez.
 */
public class BandejaDeSalida {

    private final JdbcClient jdbc;

    public BandejaDeSalida(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(SobreEvento evento) {
        jdbc.sql("""
                INSERT INTO evento_salida (id, tipo, version_esquema, negocio_id, version_objeto, ocurrido_en, datos)
                VALUES (:id, :tipo, :version, :negocio, :versionObjeto, :ocurrido, CAST(:datos AS jsonb))
                """)
                .param("id", evento.id())
                .param("tipo", evento.tipo())
                .param("version", evento.versionEsquema())
                .param("negocio", evento.negocioId())
                .param("versionObjeto", evento.versionObjeto())
                .param("ocurrido", java.sql.Timestamp.from(evento.ocurridoEn()))
                .param("datos", evento.datos())
                .update();
    }
}
