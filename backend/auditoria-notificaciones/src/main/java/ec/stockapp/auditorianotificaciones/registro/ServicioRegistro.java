package ec.stockapp.auditorianotificaciones.registro;

import ec.stockapp.contratos.eventos.SobreEvento;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registros inalterables. La entrega de eventos es al menos una vez, así que el identificador del evento es único:
 * un duplicado se ignora sin error. Las consultas reciben el negocio como primer parámetro.
 */
@Service
public class ServicioRegistro {

    public record Accion(long id, Long actorCuentaId, String accion, Object detalle, Instant ocurridoEn) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public ServicioRegistro(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Evento {@code AccionRegistrada}: {@code {"actorCuentaId":7,"accion":"ROL_CREADO","detalle":{...}}}. */
    @Transactional
    public boolean registrarAccion(SobreEvento evento) {
        if (evento.negocioId() == null) {
            return false; // una acción de negocio sin negocio no se puede ubicar: se descarta y queda en el log del consumidor
        }
        JsonNode d = json.readTree(evento.datos());
        return jdbc.sql("""
                INSERT INTO registro_accion (negocio_id, evento_id, actor_cuenta_id, accion, detalle, ocurrido_en)
                VALUES (:negocio, :evento, :actor, :accion, CAST(:detalle AS jsonb), :ocurrido)
                ON CONFLICT (evento_id) DO NOTHING
                """)
                .param("negocio", evento.negocioId()).param("evento", evento.id())
                .param("actor", d.hasNonNull("actorCuentaId") ? d.get("actorCuentaId").asLong() : null)
                .param("accion", d.get("accion").asString())
                .param("detalle", d.has("detalle") ? d.get("detalle").toString() : "{}")
                .param("ocurrido", Timestamp.from(evento.ocurridoEn())).update() > 0;
    }

    /** Evento {@code AccionAdminRegistrada}: {@code {"adminCuentaId":1,"accion":"NEGOCIO_SUSPENDIDO","detalle":{...}}}. */
    @Transactional
    public boolean registrarAccionAdmin(SobreEvento evento) {
        JsonNode d = json.readTree(evento.datos());
        return jdbc.sql("""
                INSERT INTO registro_admin (evento_id, admin_cuenta_id, negocio_id, accion, detalle, ocurrido_en)
                VALUES (:evento, :admin, :negocio, :accion, CAST(:detalle AS jsonb), :ocurrido)
                ON CONFLICT (evento_id) DO NOTHING
                """)
                .param("evento", evento.id())
                .param("admin", d.hasNonNull("adminCuentaId") ? d.get("adminCuentaId").asLong() : null)
                .param("negocio", evento.negocioId())
                .param("accion", d.get("accion").asString())
                .param("detalle", d.has("detalle") ? d.get("detalle").toString() : "{}")
                .param("ocurrido", Timestamp.from(evento.ocurridoEn())).update() > 0;
    }

    public List<Accion> consultar(long negocioId, Instant desde, Instant hasta, Long actor, String accion, int limite, int desplazamiento) {
        return jdbc.sql("""
                SELECT id, actor_cuenta_id, accion, detalle::text AS detalle, ocurrido_en
                FROM registro_accion
                WHERE negocio_id = :negocio
                  AND (CAST(:desde AS timestamptz) IS NULL OR ocurrido_en >= :desde)
                  AND (CAST(:hasta AS timestamptz) IS NULL OR ocurrido_en < :hasta)
                  AND (CAST(:actor AS bigint) IS NULL OR actor_cuenta_id = :actor)
                  AND (CAST(:accion AS text) IS NULL OR accion = :accion)
                ORDER BY ocurrido_en DESC, id DESC
                LIMIT :limite OFFSET :desplazamiento
                """)
                .param("negocio", negocioId)
                .param("desde", desde == null ? null : Timestamp.from(desde))
                .param("hasta", hasta == null ? null : Timestamp.from(hasta))
                .param("actor", actor).param("accion", accion)
                .param("limite", Math.min(Math.max(limite, 1), 200)).param("desplazamiento", Math.max(desplazamiento, 0))
                .query((rs, i) -> new Accion(rs.getLong("id"), (Long) rs.getObject("actor_cuenta_id"), rs.getString("accion"),
                        json.readTree(rs.getString("detalle")), rs.getTimestamp("ocurrido_en").toInstant()))
                .list();
    }

    public record AccionAdmin(long id, Long adminCuentaId, Long negocioId, String accion, Object detalle, Instant ocurridoEn) {
    }

    /** Para el panel del administrador (hito 4); nunca se expone en la superficie de los negocios. */
    public List<AccionAdmin> consultarAdmin(int limite, int desplazamiento) {
        return jdbc.sql("""
                SELECT id, admin_cuenta_id, negocio_id, accion, detalle::text AS detalle, ocurrido_en
                FROM registro_admin ORDER BY ocurrido_en DESC, id DESC LIMIT :limite OFFSET :desplazamiento
                """).param("limite", Math.min(Math.max(limite, 1), 200)).param("desplazamiento", Math.max(desplazamiento, 0))
                .query((rs, i) -> new AccionAdmin(rs.getLong("id"), (Long) rs.getObject("admin_cuenta_id"),
                        (Long) rs.getObject("negocio_id"), rs.getString("accion"), json.readTree(rs.getString("detalle")),
                        rs.getTimestamp("ocurrido_en").toInstant()))
                .list();
    }

    static Map<String, Object> vacio() {
        return Map.of();
    }
}
