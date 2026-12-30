package ec.stockapp.plataforma.negocio;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.plataforma.eventos.Emisor;
import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import ec.stockapp.plataforma.registro.RegistroAdmin;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Consulta de negocios y su ciclo de vida: suspender, reactivar y dar de baja (RF-48, 56, 62). Nunca borra datos. */
@Service
public class ServicioNegocios {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioNegocios.class);

    public record Negocio(long id, String ruc, String razonSocial, String nombreComercial, String tipoContribuyente, String regimen,
            long tipoNegocioId, String estado, String motivoEstado, String duenoCorreo, String duenoNombre, long versionObjeto,
            Instant creadoEn) {
    }

    public record Pagina(List<Negocio> items, long total) {
    }

    public enum Accion {
        SUSPENDER("SUSPENDIDO", Set.of("ACTIVO"), "NEGOCIO_SUSPENDIDO"),
        REACTIVAR("ACTIVO", Set.of("SUSPENDIDO", "DADO_DE_BAJA"), "NEGOCIO_REACTIVADO"),
        DAR_DE_BAJA("DADO_DE_BAJA", Set.of("ACTIVO", "SUSPENDIDO"), "NEGOCIO_DADO_DE_BAJA");

        final String destino;
        final Set<String> desde;
        final String registro;

        Accion(String destino, Set<String> desde, String registro) {
            this.destino = destino;
            this.desde = desde;
            this.registro = registro;
        }
    }

    private static final Map<String, String> ORDENES = Map.of(
            "nombre", "lower(nombre_comercial)", "ruc", "ruc", "estado", "estado", "creado", "creado_en");

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RegistroAdmin registro;
    private final Emisor emisor;
    private final ClienteIdentidad identidad;
    private final JsonMapper json;
    private final Clock reloj;

    public ServicioNegocios(JdbcClient jdbc, TransactionTemplate tx, RegistroAdmin registro, Emisor emisor, ClienteIdentidad identidad,
            JsonMapper json, Clock reloj) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.registro = registro;
        this.emisor = emisor;
        this.identidad = identidad;
        this.json = json;
        this.reloj = reloj;
    }

    static Negocio mapear(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Negocio(rs.getLong("id"), rs.getString("ruc"), rs.getString("razon_social"), rs.getString("nombre_comercial"),
                rs.getString("tipo_contribuyente"), rs.getString("regimen"), rs.getLong("tipo_negocio_id"), rs.getString("estado"),
                rs.getString("motivo_estado"), rs.getString("dueno_correo"), rs.getString("dueno_nombre"), rs.getLong("version_objeto"),
                rs.getTimestamp("creado_en").toInstant());
    }

    /** Sin distinguir mayúsculas ni tildes: se busca por nombre, razón social, RUC o correo y nombre del dueño. */
    public Pagina buscar(String texto, String estado, String orden, int limite, int desplazamiento) {
        String patron = texto == null || texto.isBlank() ? null : "%" + sinTildes(texto.trim()) + "%";
        boolean descendente = orden != null && orden.startsWith("-");
        String columna = ORDENES.getOrDefault(orden == null ? "creado" : orden.replaceFirst("^-", ""), "creado_en");
        String donde = """
                WHERE (CAST(:estado AS text) IS NULL OR estado = :estado)
                  AND (CAST(:patron AS text) IS NULL OR translate(lower(nombre_comercial || ' ' || razon_social || ' ' || ruc || ' '
                        || dueno_correo || ' ' || dueno_nombre), 'áéíóúüñ', 'aeiouun') LIKE :patron)
                """;
        long total = jdbc.sql("SELECT count(*) FROM negocio " + donde).param("estado", estado).param("patron", patron)
                .query(Long.class).single();
        List<Negocio> items = jdbc.sql("SELECT * FROM negocio " + donde + " ORDER BY " + columna + (descendente ? " DESC" : " ASC")
                + ", id LIMIT :limite OFFSET :desplazamiento")
                .param("estado", estado).param("patron", patron)
                .param("limite", Math.min(Math.max(limite, 1), 100)).param("desplazamiento", Math.max(desplazamiento, 0))
                .query((rs, i) -> mapear(rs)).list();
        return new Pagina(items, total);
    }

    static String sinTildes(String texto) {
        return Normalizer.normalize(texto.toLowerCase(), Normalizer.Form.NFD).replaceAll("\\p{Mn}", "").replace("ñ", "n");
    }

    public Negocio ficha(long id) {
        return jdbc.sql("SELECT * FROM negocio WHERE id = :id").param("id", id).query((rs, i) -> mapear(rs)).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
    }

    public Map<String, Long> resumen() {
        Map<String, Long> conteos = new LinkedHashMap<>();
        for (String estado : List.of("ACTIVO", "SUSPENDIDO", "DADO_DE_BAJA", "ALTA_PENDIENTE", "ALTA_FALLIDA")) {
            conteos.put(estado, 0L);
        }
        jdbc.sql("SELECT estado, count(*) AS n FROM negocio GROUP BY estado").query().listOfRows()
                .forEach(f -> conteos.put((String) f.get("estado"), ((Number) f.get("n")).longValue()));
        return conteos;
    }

    /**
     * Cambia el estado, lo registra y publica el evento en una sola transacción; después espera la confirmación de
     * identidad (sección 3.6) para que las sesiones se rechacen desde ese instante. Repetir la acción sobre un negocio
     * que ya está en el estado destino solo reintenta la confirmación, así que se puede insistir tras una falla.
     */
    public Negocio cambiarEstado(long adminId, long negocioId, Accion accion, String motivo, String confirmacionRuc) {
        if (motivo == null || motivo.isBlank()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe el motivo.");
        }
        tx.executeWithoutResult(estado -> {
            Negocio n = jdbc.sql("SELECT * FROM negocio WHERE id = :id FOR UPDATE").param("id", negocioId)
                    .query((rs, i) -> mapear(rs)).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
            if (n.estado().equals(accion.destino)) {
                return; // ya está así: solo falta, si acaso, la confirmación
            }
            if (!accion.desde.contains(n.estado())) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "No se puede hacer esto con un negocio en estado " + n.estado() + ".");
            }
            if (accion == Accion.DAR_DE_BAJA && !n.ruc().equals(confirmacionRuc == null ? "" : confirmacionRuc.trim())) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe el RUC del negocio para confirmar la baja.");
            }
            long version = n.versionObjeto() + 1;
            jdbc.sql("UPDATE negocio SET estado = :e, motivo_estado = :m, version_objeto = :v, actualizado_en = :ahora WHERE id = :id")
                    .param("e", accion.destino).param("m", motivo.trim()).param("v", version)
                    .param("ahora", Timestamp.from(reloj.instant())).param("id", negocioId).update();
            registro.registrar(adminId, accion.registro, negocioId, motivo.trim(), Map.of("estado", n.estado()), Map.of("estado", accion.destino));
            emisor.estadoNegocio(negocioId, accion.destino, version);
            if (accion == Accion.DAR_DE_BAJA) {
                jdbc.sql("UPDATE solicitud_baja SET estado = 'ATENDIDA', resuelta_en = :t WHERE negocio_id = :id AND estado = 'PENDIENTE'").param("t", Timestamp.from(reloj.instant()))
                        .param("id", negocioId).update();
                emisor.negocioDadoDeBaja(negocioId, version);
            }
        });
        confirmarEnIdentidad(negocioId);
        return ficha(negocioId);
    }

    /** Entrega a identidad el estado actual con su versión; idempotente (identidad conserva la versión más alta). */
    public void confirmarEnIdentidad(long negocioId) {
        Negocio n = ficha(negocioId);
        try {
            String datos = json.writeValueAsString(Map.of("estado", n.estado()));
            identidad.confirmarEstado(SobreEvento.nuevo(TiposEvento.NEGOCIO_ESTADO_CAMBIADO, negocioId, reloj.instant(), n.versionObjeto(), datos));
        } catch (ErrorNegocio e) {
            LOG.warn("Identidad no confirmó el estado del negocio {}: {}", negocioId, e.codigo());
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE,
                    "El estado quedó registrado, pero identidad todavía no lo confirmó: repite la acción para confirmarlo.");
        }
    }
}
