package ec.stockapp.plataforma.registro;

import ec.stockapp.plataforma.eventos.Emisor;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registro del administrador (RF-59, BE-26): de solo inserción, escrito en la misma transacción que el cambio, de modo
 * que no existe un cambio sin su entrada ni una entrada sin su cambio. Nunca guarda contraseñas ni documentos.
 */
@Service
public class RegistroAdmin {

    public record Entrada(long id, long adminCuentaId, String accion, Long negocioId, String motivo, Object anterior, Object nuevo,
            Instant ocurridoEn) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Emisor emisor;

    public RegistroAdmin(JdbcClient jdbc, JsonMapper json, Emisor emisor) {
        this.jdbc = jdbc;
        this.json = json;
        this.emisor = emisor;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(long adminCuentaId, String accion, Long negocioId, String motivo, Object anterior, Object nuevo) {
        jdbc.sql("""
                INSERT INTO registro_admin_local (admin_cuenta_id, accion, negocio_id, motivo, anterior, nuevo)
                VALUES (:admin, :accion, :negocio, :motivo, CAST(:anterior AS jsonb), CAST(:nuevo AS jsonb))
                """).param("admin", adminCuentaId).param("accion", accion).param("negocio", negocioId).param("motivo", motivo)
                .param("anterior", anterior == null ? null : json.writeValueAsString(anterior))
                .param("nuevo", nuevo == null ? null : json.writeValueAsString(nuevo)).update();
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("motivo", motivo);
        detalle.put("anterior", anterior);
        detalle.put("nuevo", nuevo);
        emisor.accionAdmin(adminCuentaId, negocioId, accion, detalle);
    }

    public List<Entrada> consultar(Long admin, String accion, Long negocioId, Instant desde, Instant hasta, int limite, int desplazamiento) {
        return jdbc.sql("""
                SELECT id, admin_cuenta_id, accion, negocio_id, motivo, anterior::text AS anterior, nuevo::text AS nuevo, ocurrido_en
                FROM registro_admin_local
                WHERE (CAST(:admin AS bigint) IS NULL OR admin_cuenta_id = :admin)
                  AND (CAST(:accion AS text) IS NULL OR accion = :accion)
                  AND (CAST(:negocio AS bigint) IS NULL OR negocio_id = :negocio)
                  AND (CAST(:desde AS timestamptz) IS NULL OR ocurrido_en >= :desde)
                  AND (CAST(:hasta AS timestamptz) IS NULL OR ocurrido_en < :hasta)
                ORDER BY ocurrido_en DESC, id DESC LIMIT :limite OFFSET :desplazamiento
                """).param("admin", admin).param("accion", accion).param("negocio", negocioId)
                .param("desde", desde == null ? null : Timestamp.from(desde)).param("hasta", hasta == null ? null : Timestamp.from(hasta))
                .param("limite", Math.min(Math.max(limite, 1), 200)).param("desplazamiento", Math.max(desplazamiento, 0))
                .query((rs, i) -> new Entrada(rs.getLong("id"), rs.getLong("admin_cuenta_id"), rs.getString("accion"),
                        (Long) rs.getObject("negocio_id"), rs.getString("motivo"),
                        rs.getString("anterior") == null ? null : json.readTree(rs.getString("anterior")),
                        rs.getString("nuevo") == null ? null : json.readTree(rs.getString("nuevo")),
                        rs.getTimestamp("ocurrido_en").toInstant()))
                .list();
    }
}
