package ec.stockapp.plataforma.negocio;

import com.fasterxml.jackson.annotation.JsonInclude;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import ec.stockapp.plataforma.eventos.Emisor;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lo que solo el dueño hace con la plataforma: aceptar el aviso de la factura (BE-78) y solicitar la baja del negocio (BE-34). */
@Service
public class ServicioDueno {

    public static final String AVISO_FACTURA = "factura";
    public static final int VERSION_AVISO = 1;
    public static final String TEXTO_AVISO = "Este registro no reemplaza la factura ni la nota de venta.";

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Aviso(String texto, int version, boolean aceptado, Instant aceptadoEn) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SolicitudBaja(long id, String motivo, String estado, Instant solicitadaEn, Instant resueltaEn, String aviso) {
    }

    private final JdbcClient jdbc;
    private final Emisor emisor;
    private final Clock reloj;

    public ServicioDueno(JdbcClient jdbc, Emisor emisor, Clock reloj) {
        this.jdbc = jdbc;
        this.emisor = emisor;
        this.reloj = reloj;
    }

    private static ContextoUsuario dueno() {
        ContextoUsuario c = ContextoActual.requerido();
        if (c.tipo() != TipoCuenta.NEGOCIO || c.negocioId() == null || !c.esDueno()) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO);
        }
        return c;
    }

    // ---- Aviso de la factura ----

    @Transactional(readOnly = true)
    public Aviso aviso() {
        ContextoUsuario c = dueno();
        Instant cuando = jdbc.sql("SELECT aceptado_en FROM aceptacion_aviso WHERE negocio_id = :n AND cuenta_id = :c AND aviso = :a AND version = :v").param("n", c.negocioId())
                .param("c", c.cuentaId()).param("a", AVISO_FACTURA).param("v", VERSION_AVISO).query((rs, i) -> rs.getTimestamp(1).toInstant()).optional().orElse(null);
        return new Aviso(TEXTO_AVISO, VERSION_AVISO, cuando != null, cuando);
    }

    /** Idempotente: aceptar otra vez no cambia la fecha original. */
    @Transactional
    public Aviso aceptarAviso() {
        ContextoUsuario c = dueno();
        int nuevo = jdbc.sql("""
                INSERT INTO aceptacion_aviso (negocio_id, cuenta_id, aviso, version, aceptado_en) VALUES (:n, :c, :a, :v, :t) ON CONFLICT DO NOTHING
                """).param("n", c.negocioId()).param("c", c.cuentaId()).param("a", AVISO_FACTURA).param("v", VERSION_AVISO).param("t", java.sql.Timestamp.from(reloj.instant())).update();
        if (nuevo > 0) {
            emisor.accion(c.negocioId(), c.cuentaId(), "AVISO_FACTURA_ACEPTADO", Map.of("version", VERSION_AVISO));
        }
        return aviso();
    }

    // ---- Solicitud de baja ----

    private static final String AVISO_BAJA = "La baja la ejecuta el administrador. Antes, descarga tus datos: una vez dado de baja el negocio no permite ingresar.";

    @Transactional
    public SolicitudBaja solicitarBaja(String motivo) {
        ContextoUsuario c = dueno();
        if (motivo == null || motivo.isBlank() || motivo.length() > 500) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Cuéntanos el motivo (hasta 500 caracteres).");
        }
        String estado = jdbc.sql("SELECT estado FROM negocio WHERE id = :n").param("n", c.negocioId()).query(String.class).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        if (estado.equals("DADO_DE_BAJA")) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "El negocio ya está dado de baja.");
        }
        Long existente = jdbc.sql("SELECT id FROM solicitud_baja WHERE negocio_id = :n AND estado = 'PENDIENTE'").param("n", c.negocioId()).query(Long.class).optional().orElse(null);
        if (existente != null) {
            return ver(c.negocioId(), existente);
        }
        long id = jdbc.sql("INSERT INTO solicitud_baja (negocio_id, solicitada_por, motivo, estado, solicitada_en) VALUES (:n, :u, :m, 'PENDIENTE', :t) RETURNING id").param("n", c.negocioId())
                .param("u", c.cuentaId()).param("m", motivo.trim()).param("t", java.sql.Timestamp.from(reloj.instant())).query(Long.class).single();
        emisor.accion(c.negocioId(), c.cuentaId(), "BAJA_SOLICITADA", Map.of("solicitudId", id));
        return ver(c.negocioId(), id);
    }

    @Transactional(readOnly = true)
    public SolicitudBaja solicitudActual() {
        ContextoUsuario c = dueno();
        Long id = jdbc.sql("SELECT id FROM solicitud_baja WHERE negocio_id = :n ORDER BY id DESC LIMIT 1").param("n", c.negocioId()).query(Long.class).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        return ver(c.negocioId(), id);
    }

    @Transactional
    public SolicitudBaja cancelarBaja() {
        ContextoUsuario c = dueno();
        Long id = jdbc.sql("SELECT id FROM solicitud_baja WHERE negocio_id = :n AND estado = 'PENDIENTE'").param("n", c.negocioId()).query(Long.class).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        jdbc.sql("UPDATE solicitud_baja SET estado = 'CANCELADA', resuelta_en = :t WHERE negocio_id = :n AND id = :id").param("t", java.sql.Timestamp.from(reloj.instant())).param("n", c.negocioId())
                .param("id", id).update();
        emisor.accion(c.negocioId(), c.cuentaId(), "BAJA_CANCELADA", Map.of("solicitudId", id));
        return ver(c.negocioId(), id);
    }

    private SolicitudBaja ver(long negocio, long id) {
        return jdbc.sql("SELECT id, motivo, estado, solicitada_en, resuelta_en FROM solicitud_baja WHERE negocio_id = :n AND id = :id").param("n", negocio).param("id", id)
                .query((rs, i) -> new SolicitudBaja(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant(), rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant(),
                        rs.getString(3).equals("PENDIENTE") ? AVISO_BAJA : null))
                .single();
    }
}
