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

/**
 * Reemplazo de un dueño (RF-57, RF-60, BE-22). Plataforma verifica y registra; identidad cambia la cuenta, cierra las sesiones y avisa a los demás dueños.
 * En una sociedad hace falta el documento que acredite el traspaso; en una persona natural solo se corrigen los datos del mismo titular
 * (un traspaso a otra persona exige un negocio nuevo con el RUC del nuevo titular).
 */
@Service
public class ServicioReemplazoDueno {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioReemplazoDueno.class);

    public record Peticion(long membresiaId, String nombre, String correo, String telefono, String verificado, String documentoTraspaso, String motivo) {
    }

    public record Resultado(long membresiaId, long cuentaId, String claveTemporal, int diasDeVigencia, String aviso) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RegistroAdmin registro;
    private final ClienteIdentidad identidad;
    private final JsonMapper json;

    public ServicioReemplazoDueno(JdbcClient jdbc, TransactionTemplate tx, RegistroAdmin registro, ClienteIdentidad identidad, JsonMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.registro = registro;
        this.identidad = identidad;
        this.json = json;
    }

    private static boolean blanco(String s) {
        return s == null || s.isBlank();
    }

    private String[] negocio(long negocioId) {
        return jdbc.sql("SELECT estado, tipo_contribuyente FROM negocio WHERE id = :id").param("id", negocioId).query((rs, i) -> new String[] {rs.getString(1), rs.getString(2)}).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
    }

    public List<ClienteIdentidad.DuenoActual> duenos(long negocioId) {
        negocio(negocioId);
        return identidad.duenos(negocioId);
    }

    public Resultado reemplazar(long adminId, long negocioId, Peticion p) {
        String[] n = negocio(negocioId);
        if (!n[0].equals("ACTIVO") && !n[0].equals("SUSPENDIDO")) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Solo se reemplaza un dueño en un negocio activo o suspendido.");
        }
        if (blanco(p.verificado()) || p.verificado().trim().length() < 5) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Indica qué verificaste del nuevo dueño (cédula o RUC, correo registrado y datos del negocio).");
        }
        if (n[1].equals("SOCIEDAD") && (blanco(p.documentoTraspaso()) || p.documentoTraspaso().trim().length() < 5)) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "En una sociedad indica el documento que acredita el traspaso que verificaste.");
        }
        if (blanco(p.motivo())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe el motivo.");
        }
        if (blanco(p.nombre()) || blanco(p.correo())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe el nombre y el correo del nuevo dueño.");
        }
        var anterior = identidad.duenos(negocioId).stream().filter(d -> d.membresiaId() == p.membresiaId()).findFirst()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "Ese dueño no existe en el negocio."));
        var hecho = identidad.reemplazarDueno(adminId, negocioId, p.membresiaId(), p.nombre().trim(), p.correo().trim(), p.telefono());
        try {
            tx.executeWithoutResult(s -> {
                Map<String, Object> antes = Map.of("membresiaId", p.membresiaId(), "nombre", anterior.nombre(), "correo", anterior.correo());
                Map<String, Object> despues = Map.of("membresiaId", p.membresiaId(), "nombre", p.nombre().trim(), "correo", p.correo().trim());
                Map<String, Object> verificacion = new java.util.LinkedHashMap<>();
                verificacion.put("verificado", p.verificado().trim());
                if (!blanco(p.documentoTraspaso())) {
                    verificacion.put("documentoTraspaso", p.documentoTraspaso().trim());
                }
                jdbc.sql("INSERT INTO tramite_soporte (negocio_id, tipo, admin_cuenta_id, verificado, resultado) VALUES (:n, 'REEMPLAZO_DUENO', :a, :v, CAST(:r AS jsonb))")
                        .param("n", negocioId).param("a", adminId).param("v", p.verificado().trim())
                        .param("r", json.writeValueAsString(Map.of("anterior", antes, "nuevo", despues, "verificacion", verificacion, "motivo", p.motivo().trim()))).update();
                registro.registrar(adminId, "DUENO_REEMPLAZADO", negocioId, p.motivo().trim(), antes, despues);
            });
        } catch (RuntimeException e) {
            // La cuenta ya cambió (y identidad dejó su propio registro del administrador): no se pierde la contraseña temporal por esto.
            LOG.error("El reemplazo del dueño {} del negocio {} se hizo en identidad pero no quedó el trámite en plataforma", p.membresiaId(), negocioId, e);
        }
        return new Resultado(hecho.membresiaId(), hecho.cuentaId(), hecho.claveTemporal(), hecho.diasDeVigencia(),
                "Entrega la contraseña temporal por una llamada al teléfono registrado del negocio, no por el mismo medio de la solicitud. Se muestra una sola vez.");
    }
}
