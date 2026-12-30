package ec.stockapp.plataforma.negocio;

import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import org.slf4j.LoggerFactory;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.validadores.Ruc;
import ec.stockapp.plataforma.registro.RegistroAdmin;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Corrección del RUC, la razón social o el tipo de contribuyente (RF-58, BE-22). Solo el administrador, tras verificar documentos (RF-60):
 * se guarda qué verificó (sin copias) y el valor anterior, en el trámite y en el registro del administrador.
 */
@Service
public class ServicioCorrecciones {

    public record Correccion(String ruc, String razonSocial, String tipoContribuyente, String verificado, String motivo) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RegistroAdmin registro;
    private final JsonMapper json;
    private final Clock reloj;
    private final ServicioNegocios negocios;
    private final ec.stockapp.plataforma.integracion.ClienteIdentidad identidad;
    private final ec.stockapp.plataforma.eventos.Emisor emisor;

    public ServicioCorrecciones(ServicioNegocios negocios, JdbcClient jdbc, TransactionTemplate tx, RegistroAdmin registro, JsonMapper json, Clock reloj,
            ec.stockapp.plataforma.integracion.ClienteIdentidad identidad, ec.stockapp.plataforma.eventos.Emisor emisor) {
        this.identidad = identidad;
        this.emisor = emisor;
        this.negocios = negocios;
        this.jdbc = jdbc;
        this.tx = tx;
        this.registro = registro;
        this.json = json;
        this.reloj = reloj;
    }

    private static boolean blanco(String s) {
        return s == null || s.isBlank();
    }

    public ServicioNegocios.Negocio corregir(long adminId, long negocioId, Correccion c) {
        if (blanco(c.verificado()) || c.verificado().trim().length() < 5) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Indica qué documentos verificaste (por ejemplo: cédula, RUC y correo registrado).");
        }
        if (blanco(c.motivo())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe el motivo.");
        }
        if (blanco(c.ruc()) && blanco(c.razonSocial()) && blanco(c.tipoContribuyente())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "No hay nada que corregir.");
        }
        try {
            tx.executeWithoutResult(estado -> {
                var actual = jdbc.sql("SELECT ruc, razon_social, tipo_contribuyente, estado, version_objeto FROM negocio WHERE id = :id FOR UPDATE").param("id", negocioId)
                        .query((rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)}).optional()
                        .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
                if ("ALTA_PENDIENTE".equals(actual[3]) || "ALTA_FALLIDA".equals(actual[3])) {
                    throw new ErrorNegocio(CodigoError.CONFLICTO, "El alta de este negocio no terminó: no se puede corregir todavía.");
                }
                String ruc = blanco(c.ruc()) ? (String) actual[0] : c.ruc().trim();
                String razon = blanco(c.razonSocial()) ? (String) actual[1] : c.razonSocial().trim();
                Ruc.validar(ruc);
                String tipoEsperado = Ruc.tipo(ruc) == Ruc.Tipo.SOCIEDAD_PRIVADA ? "SOCIEDAD" : "PERSONA_NATURAL";
                String tipo = blanco(c.tipoContribuyente()) ? tipoEsperado : c.tipoContribuyente().trim();
                if (!tipo.equals(tipoEsperado)) {
                    throw new ErrorNegocio(CodigoError.VALIDACION, "El tipo de contribuyente no corresponde al RUC.");
                }
                if (ruc.equals(actual[0]) && razon.equals(actual[1]) && tipo.equals(actual[2])) {
                    throw new ErrorNegocio(CodigoError.VALIDACION, "No hay nada que corregir.");
                }
                jdbc.sql("UPDATE negocio SET ruc = :r, razon_social = :rs, tipo_contribuyente = :t, version_objeto = version_objeto + 1, actualizado_en = :ahora WHERE id = :id")
                        .param("r", ruc).param("rs", razon).param("t", tipo).param("ahora", Timestamp.from(reloj.instant())).param("id", negocioId).update();
                Map<String, Object> antes = new LinkedHashMap<>(Map.of("ruc", actual[0], "razonSocial", actual[1], "tipoContribuyente", actual[2]));
                Map<String, Object> despues = new LinkedHashMap<>(Map.of("ruc", ruc, "razonSocial", razon, "tipoContribuyente", tipo));
                jdbc.sql("INSERT INTO tramite_soporte (negocio_id, tipo, admin_cuenta_id, verificado, resultado) VALUES (:n, 'CORRECCION_DATOS', :a, :v, CAST(:r AS jsonb))")
                        .param("n", negocioId).param("a", adminId).param("v", c.verificado().trim())
                        .param("r", json.writeValueAsString(Map.of("anterior", antes, "nuevo", despues, "motivo", c.motivo().trim()))).update();
                registro.registrar(adminId, "NEGOCIO_DATOS_CORREGIDOS", negocioId, c.motivo().trim(), antes, despues);
            });
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.RUC_YA_EXISTE);
        }
        avisarADuenos(negocioId);
        return negocios.ficha(negocioId);
    }

    /** Mejor esfuerzo: la corrección ya está hecha y registrada; si identidad no responde, el aviso no se pierde la corrección sino que se anota. */
    private void avisarADuenos(long negocioId) {
        try {
            var ficha = negocios.ficha(negocioId);
            var duenos = identidad.duenos(negocioId).stream().filter(ClienteIdentidad.DuenoActual::activa).toList();
            tx.executeWithoutResult(e -> duenos.forEach(d -> emisor.correo(negocioId, "datos-negocio-corregidos", d.correo(),
                    Map.of("ruc", ficha.ruc(), "razonSocial", ficha.razonSocial()))));
        } catch (RuntimeException e) {
            LoggerFactory.getLogger(ServicioCorrecciones.class).warn("No se pudo avisar a los dueños del negocio {} de la corrección", negocioId, e);
        }
    }
}
