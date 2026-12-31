package ec.stockapp.plataforma.negocio;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import ec.stockapp.plataforma.registro.RegistroAdmin;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Recuperación de acceso como trámite de soporte con verificación (RF-47, RF-60, BE-22): quién verificó qué, sin copias de documentos. */
@Service
public class ServicioRecuperacionAcceso {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioRecuperacionAcceso.class);

    public record Peticion(long membresiaId, String correoNuevo, String verificado, String motivo) {
    }

    public record Resultado(long membresiaId, long cuentaId, String claveTemporal, int diasDeVigencia, boolean correoCambiado, String aviso) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RegistroAdmin registro;
    private final ClienteIdentidad identidad;
    private final JsonMapper json;

    public ServicioRecuperacionAcceso(JdbcClient jdbc, TransactionTemplate tx, RegistroAdmin registro, ClienteIdentidad identidad, JsonMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.registro = registro;
        this.identidad = identidad;
        this.json = json;
    }

    private static boolean blanco(String s) {
        return s == null || s.isBlank();
    }

    private void negocioVigente(long negocioId) {
        String estado = jdbc.sql("SELECT estado FROM negocio WHERE id = :id").param("id", negocioId).query(String.class).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        if (!estado.equals("ACTIVO") && !estado.equals("SUSPENDIDO")) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Solo se recupera el acceso en un negocio activo o suspendido.");
        }
    }

    public List<ClienteIdentidad.MiembroActual> miembros(long negocioId) {
        negocioVigente(negocioId);
        return identidad.miembros(negocioId);
    }

    public Resultado recuperar(long adminId, long negocioId, Peticion p) {
        negocioVigente(negocioId);
        if (blanco(p.verificado()) || p.verificado().trim().length() < 5) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Indica qué verificaste de la persona (cédula, correo registrado, datos del negocio).");
        }
        if (blanco(p.motivo())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe el motivo.");
        }
        var antes = identidad.miembros(negocioId).stream().filter(m -> m.membresiaId() == p.membresiaId()).findFirst()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "Esa persona no pertenece al negocio."));
        var hecho = identidad.recuperarAcceso(adminId, negocioId, p.membresiaId(), blanco(p.correoNuevo()) ? null : p.correoNuevo().trim());
        try {
            tx.executeWithoutResult(s -> {
                Map<String, Object> anterior = Map.of("membresiaId", p.membresiaId(), "correo", antes.correo(), "esDueno", antes.esDueno());
                Map<String, Object> nuevo = Map.of("membresiaId", p.membresiaId(), "claveTemporalAsignada", true, "correoCambiado", hecho.correoCambiado());
                jdbc.sql("INSERT INTO tramite_soporte (negocio_id, tipo, admin_cuenta_id, verificado, resultado) VALUES (:n, 'RECUPERACION_ACCESO', :a, :v, CAST(:r AS jsonb))")
                        .param("n", negocioId).param("a", adminId).param("v", p.verificado().trim())
                        .param("r", json.writeValueAsString(Map.of("anterior", anterior, "nuevo", nuevo, "motivo", p.motivo().trim()))).update();
                registro.registrar(adminId, "ACCESO_RECUPERADO", negocioId, p.motivo().trim(), anterior, nuevo);
            });
        } catch (RuntimeException e) {
            LOG.error("El acceso de la membresía {} del negocio {} se recuperó en identidad pero no quedó el trámite en plataforma", p.membresiaId(), negocioId, e);
        }
        return new Resultado(hecho.membresiaId(), hecho.cuentaId(), hecho.claveTemporal(), hecho.diasDeVigencia(), hecho.correoCambiado(),
                "Entrega la contraseña temporal por una llamada al teléfono registrado del negocio, no por el mismo medio de la solicitud. Se muestra una sola vez.");
    }
}
