package ec.stockapp.plataforma.negocio;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.validadores.Ruc;
import ec.stockapp.plataforma.eventos.Emisor;
import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import ec.stockapp.plataforma.integracion.ClienteInventario;
import ec.stockapp.plataforma.registro.RegistroAdmin;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Alta de un negocio (sección 3.6): la única saga del MVP. Cada paso se puede repetir sin efectos dobles, y el avance
 * queda guardado para que el administrador vea qué falta y lo reintente.
 */
@Service
public class ServicioAlta {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioAlta.class);

    public record Peticion(String ruc, String razonSocial, String nombreComercial, String tipoContribuyente, String regimen,
            long tipoNegocioId, String nombrePrimerLocal, String duenoCorreo, String duenoNombre, String duenoTelefono) {
    }

    /** {@code claveTemporal} solo se entrega en la llamada que creó la cuenta del dueño; no se guarda en ninguna parte. */
    public record Resultado(long negocioId, String estado, Map<String, String> pasos, String ultimoError, String claveTemporal) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RegistroAdmin registro;
    private final Emisor emisor;
    private final ClienteIdentidad identidad;
    private final ClienteInventario inventario;
    private final ServicioNegocios negocios;
    private final Clock reloj;

    public ServicioAlta(JdbcClient jdbc, TransactionTemplate tx, RegistroAdmin registro, Emisor emisor, ClienteIdentidad identidad,
            ClienteInventario inventario, ServicioNegocios negocios, Clock reloj) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.registro = registro;
        this.emisor = emisor;
        this.identidad = identidad;
        this.inventario = inventario;
        this.negocios = negocios;
        this.reloj = reloj;
    }

    public Resultado crear(long adminId, Peticion p) {
        validar(p);
        UUID altaId = UUID.randomUUID();
        long negocioId;
        try {
            negocioId = tx.execute(estado -> {
                long id = jdbc.sql("""
                        INSERT INTO negocio (ruc, razon_social, nombre_comercial, tipo_contribuyente, regimen, tipo_negocio_id, estado,
                                             dueno_correo, dueno_nombre, creado_por)
                        VALUES (:ruc, :razon, :comercial, :tipo, :regimen, :tipoNegocio, 'ALTA_PENDIENTE', :correo, :nombre, :admin)
                        RETURNING id
                        """).param("ruc", p.ruc()).param("razon", p.razonSocial().trim()).param("comercial", p.nombreComercial().trim())
                        .param("tipo", p.tipoContribuyente()).param("regimen", p.regimen()).param("tipoNegocio", p.tipoNegocioId())
                        .param("correo", p.duenoCorreo().trim()).param("nombre", p.duenoNombre().trim()).param("admin", adminId)
                        .query(Long.class).single();
                jdbc.sql("""
                        INSERT INTO alta_negocio (negocio_id, alta_id, dueno_telefono, nombre_primer_local)
                        VALUES (:id, :alta, :telefono, :local)
                        """).param("id", id).param("alta", altaId).param("telefono", p.duenoTelefono())
                        .param("local", (p.nombrePrimerLocal() == null || p.nombrePrimerLocal().isBlank() ? p.nombreComercial() : p.nombrePrimerLocal()).trim())
                        .update();
                registro.registrar(adminId, "NEGOCIO_ALTA_INICIADA", id, null, null, Map.of("ruc", p.ruc(), "razonSocial", p.razonSocial().trim()));
                return id;
            });
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.RUC_YA_EXISTE);
        }
        return ejecutar(negocioId, adminId);
    }

    private void validar(Peticion p) {
        Ruc.validar(p.ruc());
        boolean sociedad = Ruc.tipo(p.ruc()) == Ruc.Tipo.SOCIEDAD_PRIVADA;
        if (!(sociedad ? "SOCIEDAD" : "PERSONA_NATURAL").equals(p.tipoContribuyente())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El tipo de contribuyente no corresponde al RUC.");
        }
        if (!java.util.Set.of("GENERAL", "RIMPE_EMPRENDEDOR", "RIMPE_NEGOCIO_POPULAR").contains(p.regimen())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El régimen tributario no es válido.");
        }
        if (blanco(p.razonSocial()) || blanco(p.nombreComercial()) || blanco(p.duenoNombre())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Faltan datos del negocio o del dueño.");
        }
        if (p.duenoCorreo() == null || !p.duenoCorreo().trim().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El correo del dueño no es válido.");
        }
        Boolean tipoActivo = jdbc.sql("SELECT activo FROM tipo_negocio WHERE id = :id").param("id", p.tipoNegocioId())
                .query(Boolean.class).optional().orElse(null);
        if (tipoActivo == null || !tipoActivo) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El tipo de negocio no existe o está inactivo.");
        }
    }

    private static boolean blanco(String s) {
        return s == null || s.isBlank();
    }

    /** Estado del avance, para que el panel muestre qué pasos están hechos. */
    public Resultado avance(long negocioId) {
        return leer(negocioId, null);
    }

    public Resultado reintentar(long adminId, long negocioId) {
        String estado = negocios.ficha(negocioId).estado();
        Resultado actual = avance(negocioId);
        boolean faltaAlgo = actual.pasos().containsValue("PENDIENTE");
        // la activación puede quedar a medias: el negocio ya figura ACTIVO pero identidad aún no lo confirmó
        if (!faltaAlgo || !("ALTA_PENDIENTE".equals(estado) || "ACTIVO".equals(estado))) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "El alta de este negocio no está pendiente.");
        }
        tx.executeWithoutResult(e -> registro.registrar(adminId, "NEGOCIO_ALTA_REINTENTADA", negocioId, null, null, null));
        return ejecutar(negocioId, adminId);
    }

    /** Corre los pasos pendientes en orden. Se detiene en el primero que falle y deja el error visible. */
    private Resultado ejecutar(long negocioId, long adminId) {
        Map<String, Object> alta = jdbc.sql("""
                SELECT a.*, n.dueno_correo, n.dueno_nombre, n.tipo_negocio_id FROM alta_negocio a JOIN negocio n ON n.id = a.negocio_id
                WHERE a.negocio_id = :id
                """).param("id", negocioId).query().singleRow();
        String claveTemporal = null;

        if ("PENDIENTE".equals(alta.get("paso_identidad"))) {
            try {
                ClienteIdentidad.Dueno dueno = identidad.altaDeNegocio(negocioId, "ALTA_PENDIENTE", (String) alta.get("dueno_correo"),
                        (String) alta.get("dueno_nombre"), (String) alta.get("dueno_telefono"));
                claveTemporal = dueno.claveTemporal();
                marcarPaso(negocioId, "paso_identidad", "HECHO");
            } catch (ErrorNegocio e) {
                if (e.codigo() == CodigoError.CORREO_YA_EXISTE) {
                    fallarAlta(negocioId, adminId, "El correo del dueño ya tiene una cuenta.");
                    throw e;
                }
                return pendiente(negocioId, e, null);
            }
        }
        if ("PENDIENTE".equals(alta.get("paso_inventario"))) {
            if (inventario.disponible()) {
                try {
                    long tipoId = ((Number) alta.get("tipo_negocio_id")).longValue();
                    boolean controlaLotes = Boolean.TRUE.equals(jdbc.sql("SELECT controla_lotes FROM tipo_negocio WHERE id = :t")
                            .param("t", tipoId).query(Boolean.class).single());
                    var categorias = jdbc.sql("SELECT nombre FROM tipo_negocio_categoria WHERE tipo_negocio_id = :t ORDER BY nombre")
                            .param("t", tipoId).query(String.class).list();
                    inventario.crearPrimerLocal((UUID) alta.get("alta_id"), negocioId, (String) alta.get("nombre_primer_local"), controlaLotes, categorias);
                    marcarPaso(negocioId, "paso_inventario", "HECHO");
                } catch (RuntimeException e) {
                    return pendiente(negocioId, e instanceof ErrorNegocio en ? en : new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE), claveTemporal);
                }
            } else {
                marcarPaso(negocioId, "paso_inventario", "OMITIDO");
            }
        }
        if ("PENDIENTE".equals(alta.get("paso_activacion"))) {
            tx.executeWithoutResult(e -> {
                var n = jdbc.sql("SELECT estado, version_objeto FROM negocio WHERE id = :id FOR UPDATE").param("id", negocioId).query().singleRow();
                if ("ALTA_PENDIENTE".equals(n.get("estado"))) {
                    long version = ((Number) n.get("version_objeto")).longValue() + 1;
                    jdbc.sql("UPDATE negocio SET estado = 'ACTIVO', version_objeto = :v, actualizado_en = :ahora WHERE id = :id")
                            .param("v", version).param("ahora", Timestamp.from(reloj.instant())).param("id", negocioId).update();
                    registro.registrar(adminId, "NEGOCIO_ALTA_COMPLETADA", negocioId, null, Map.of("estado", "ALTA_PENDIENTE"), Map.of("estado", "ACTIVO"));
                    emisor.estadoNegocio(negocioId, "ACTIVO", version);
                }
            });
            try {
                negocios.confirmarEnIdentidad(negocioId);
                marcarPaso(negocioId, "paso_activacion", "HECHO");
            } catch (ErrorNegocio e) {
                return pendiente(negocioId, e, claveTemporal);
            }
        }
        jdbc.sql("UPDATE alta_negocio SET ultimo_error = NULL WHERE negocio_id = :id").param("id", negocioId).update();
        return leer(negocioId, claveTemporal);
    }

    private void marcarPaso(long negocioId, String paso, String valor) {
        // el nombre de la columna sale de constantes de este archivo, nunca de la petición
        jdbc.sql("UPDATE alta_negocio SET " + paso + " = :v, actualizado_en = :ahora WHERE negocio_id = :id")
                .param("v", valor).param("ahora", Timestamp.from(reloj.instant())).param("id", negocioId).update();
    }

    private Resultado pendiente(long negocioId, ErrorNegocio error, String claveTemporal) {
        LOG.warn("Alta del negocio {} detenida: {}", negocioId, error.codigo());
        jdbc.sql("UPDATE alta_negocio SET ultimo_error = :e, actualizado_en = :ahora WHERE negocio_id = :id")
                .param("e", error.codigo().name()).param("ahora", Timestamp.from(reloj.instant())).param("id", negocioId).update();
        return leer(negocioId, claveTemporal);
    }

    /** El correo se ocupó mientras tanto: el negocio nunca llegó a existir y su RUC queda libre. */
    private void fallarAlta(long negocioId, long adminId, String motivo) {
        tx.executeWithoutResult(e -> {
            long version = jdbc.sql("UPDATE negocio SET estado = 'ALTA_FALLIDA', version_objeto = version_objeto + 1, actualizado_en = :ahora "
                    + "WHERE id = :id RETURNING version_objeto").param("ahora", Timestamp.from(reloj.instant())).param("id", negocioId)
                    .query(Long.class).single();
            jdbc.sql("UPDATE alta_negocio SET ultimo_error = :m WHERE negocio_id = :id").param("m", motivo).param("id", negocioId).update();
            registro.registrar(adminId, "NEGOCIO_ALTA_FALLIDA", negocioId, motivo, Map.of("estado", "ALTA_PENDIENTE"), Map.of("estado", "ALTA_FALLIDA"));
            emisor.estadoNegocio(negocioId, "ALTA_FALLIDA", version);
        });
    }

    private Resultado leer(long negocioId, String claveTemporal) {
        Map<String, Object> a = jdbc.sql("""
                SELECT n.estado, a.paso_identidad, a.paso_inventario, a.paso_activacion, a.ultimo_error
                FROM alta_negocio a JOIN negocio n ON n.id = a.negocio_id WHERE a.negocio_id = :id
                """).param("id", negocioId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        Map<String, String> pasos = new LinkedHashMap<>();
        pasos.put("identidad", (String) a.get("paso_identidad"));
        pasos.put("inventario", (String) a.get("paso_inventario"));
        pasos.put("activacion", (String) a.get("paso_activacion"));
        return new Resultado(negocioId, (String) a.get("estado"), pasos, (String) a.get("ultimo_error"), claveTemporal);
    }
}
