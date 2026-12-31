package ec.stockapp.plataforma.exportacion;

import com.fasterxml.jackson.annotation.JsonInclude;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import ec.stockapp.kerneldatos.almacen.AlmacenObjetos;
import ec.stockapp.plataforma.eventos.Emisor;
import ec.stockapp.plataforma.integracion.ClienteExportacion;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * «Descargar mis datos» (RF-45, §9.3): solo el dueño la pide; plataforma le pide su parte a inventario y a identidad en segundo plano,
 * arma un solo ZIP en el almacén de objetos y entrega un enlace firmado de vida corta. Cada solicitud queda en el registro de acciones.
 */
@Service
public class ServicioExportaciones {

    private static final Logger LOG = LoggerFactory.getLogger(ServicioExportaciones.class);
    static final int MAX_POR_DIA = 5;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Exportacion(long id, String estado, Instant solicitadaEn, Instant listaEn, Instant expiraEn, Long bytes, String enlace, Instant enlaceVenceEn) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final AlmacenObjetos almacen;
    private final ClienteExportacion partes;
    private final Emisor emisor;
    private final Clock reloj;
    private final Executor ejecutor;
    private final byte[] claveFirma;
    private final Duration vidaEnlace;
    private final Duration vidaArchivo;

    public ServicioExportaciones(JdbcClient jdbc, TransactionTemplate tx, AlmacenObjetos almacen, ClienteExportacion partes, Emisor emisor, Clock reloj,
            @Qualifier("ejecutorExportaciones") Executor ejecutor, @Value("${stockapp.exportaciones.clave-firma:}") String claveFirma,
            @Value("${stockapp.exportaciones.vida-enlace:PT10M}") Duration vidaEnlace, @Value("${stockapp.exportaciones.vida-archivo:P7D}") Duration vidaArchivo) {
        if (claveFirma == null || claveFirma.length() < 32) {
            throw new IllegalStateException("Falta stockapp.exportaciones.clave-firma (mínimo 32 caracteres, del gestor de secretos)");
        }
        this.jdbc = jdbc;
        this.tx = tx;
        this.almacen = almacen;
        this.partes = partes;
        this.emisor = emisor;
        this.reloj = reloj;
        this.ejecutor = ejecutor;
        this.claveFirma = claveFirma.getBytes(StandardCharsets.UTF_8);
        this.vidaEnlace = vidaEnlace;
        this.vidaArchivo = vidaArchivo;
    }

    private static ContextoUsuario dueno() {
        ContextoUsuario c = ContextoActual.requerido();
        if (c.tipo() != TipoCuenta.NEGOCIO || c.negocioId() == null || !c.esDueno()) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO);
        }
        return c;
    }

    // ---- Solicitar ----

    /** Pedir otra mientras hay una en curso devuelve la misma. */
    public Exportacion solicitar() {
        ContextoUsuario c = dueno();
        long n = c.negocioId();
        long[] nueva = {0};
        Exportacion enCurso = tx.execute(estado -> {
            Long actual = jdbc.sql("SELECT id FROM exportacion WHERE negocio_id = :n AND estado = 'PENDIENTE'").param("n", n).query(Long.class).optional().orElse(null);
            if (actual != null) {
                return vista(n, actual);
            }
            Instant desde = reloj.instant().minus(Duration.ofDays(1));
            long hoy = jdbc.sql("SELECT count(*) FROM exportacion WHERE negocio_id = :n AND solicitada_en > :d").param("n", n).param("d", java.sql.Timestamp.from(desde)).query(Long.class)
                    .single();
            if (hoy >= MAX_POR_DIA) {
                throw new ErrorNegocio(CodigoError.DEMASIADAS_PETICIONES, "Ya pediste " + MAX_POR_DIA + " descargas hoy. Inténtalo mañana.");
            }
            long id = jdbc.sql("INSERT INTO exportacion (negocio_id, solicitada_por, estado, solicitada_en) VALUES (:n, :u, 'PENDIENTE', :t) RETURNING id").param("n", n)
                    .param("u", c.cuentaId()).param("t", java.sql.Timestamp.from(reloj.instant())).query(Long.class).single();
            emisor.accion(n, c.cuentaId(), "EXPORTACION_SOLICITADA", Map.of("exportacionId", id));
            nueva[0] = id;
            return null;
        });
        if (enCurso != null) {
            return enCurso;
        }
        long id = nueva[0];
        ejecutor.execute(() -> procesar(n, id));
        return vista(n, id);
    }

    // ---- Segundo plano ----

    /** Pública para el ejecutor y las pruebas; nunca lanza: una falla deja la solicitud en FALLIDA. */
    public void procesar(long negocioId, long id) {
        String clave = "exportaciones/" + negocioId + "/" + UUID.randomUUID() + ".zip";
        try {
            byte[] zip = armar(negocioId);
            almacen.guardar(clave, zip);
            Instant ahora = reloj.instant();
            tx.executeWithoutResult(s -> jdbc.sql("""
                    UPDATE exportacion SET estado = 'LISTA', clave_objeto = :k, bytes = :b, lista_en = :t, expira_en = :e
                    WHERE negocio_id = :n AND id = :id AND estado = 'PENDIENTE'
                    """).param("k", clave).param("b", zip.length).param("t", java.sql.Timestamp.from(ahora)).param("e", java.sql.Timestamp.from(ahora.plus(vidaArchivo)))
                    .param("n", negocioId).param("id", id).update());
        } catch (RuntimeException e) {
            LOG.warn("Falló la exportación {} del negocio {}", id, negocioId, e);
            try {
                almacen.borrar(clave);
            } catch (RuntimeException ignorada) {
                // nunca llegó a guardarse
            }
            tx.executeWithoutResult(s -> jdbc.sql("UPDATE exportacion SET estado = 'FALLIDA', motivo_falla = :m WHERE negocio_id = :n AND id = :id AND estado = 'PENDIENTE'")
                    .param("m", "No se pudo generar el archivo. Inténtalo de nuevo.").param("n", negocioId).param("id", id).update());
        }
    }

    private byte[] armar(long negocioId) {
        Map<String, byte[]> porServicio = new LinkedHashMap<>();
        porServicio.put("inventario", partes.parte("inventario", negocioId));
        porServicio.put("identidad", partes.parte("identidad", negocioId));
        try (var salida = new ByteArrayOutputStream(); var zip = new ZipOutputStream(salida, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("LEEME.txt"));
            zip.write(("Datos del negocio exportados el " + reloj.instant() + ".\r\nCada carpeta trae un archivo CSV (UTF-8, separado por comas) por tipo de información.\r\n"
                    + "Los textos que empiezan con = + - @ llevan una comilla simple delante para que la hoja de cálculo no los tome como fórmula.\r\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (var parte : porServicio.entrySet()) {
                try (var entrada = new ZipInputStream(new ByteArrayInputStream(parte.getValue()), StandardCharsets.UTF_8)) {
                    ZipEntry e;
                    while ((e = entrada.getNextEntry()) != null) {
                        String nombre = e.getName();
                        if (nombre.contains("..") || nombre.contains("/") || nombre.contains("\\")) {
                            throw new IllegalStateException("Nombre de archivo no válido en la parte " + parte.getKey());
                        }
                        zip.putNextEntry(new ZipEntry(parte.getKey() + "/" + nombre));
                        entrada.transferTo(zip);
                        zip.closeEntry();
                    }
                }
            }
            zip.finish();
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- Consulta y descarga ----

    public Exportacion ver(long id) {
        return vista(dueno().negocioId(), id);
    }

    public List<Exportacion> listar() {
        long n = dueno().negocioId();
        return jdbc.sql("SELECT id FROM exportacion WHERE negocio_id = :n ORDER BY id DESC LIMIT 20").param("n", n).query(Long.class).list().stream().map(id -> vista(n, id)).toList();
    }

    private Exportacion vista(long n, long id) {
        var f = jdbc.sql("SELECT estado, solicitada_en, lista_en, expira_en, bytes FROM exportacion WHERE negocio_id = :n AND id = :id").param("n", n).param("id", id)
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getTimestamp(2).toInstant(), rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant(),
                        rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant(), rs.getObject(5) == null ? null : rs.getLong(5)})
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        String estado = (String) f[0];
        Instant expira = (Instant) f[3];
        String enlace = null;
        Instant vence = null;
        if (estado.equals("LISTA") && expira != null && expira.isAfter(reloj.instant())) {
            vence = reloj.instant().plus(vidaEnlace);
            enlace = "/api/v1/exportaciones/" + id + "/archivo?negocio=" + n + "&vence=" + vence.getEpochSecond() + "&firma=" + firmar(n, id, vence.getEpochSecond());
        }
        return new Exportacion(id, estado, (Instant) f[1], (Instant) f[2], expira, (Long) f[4], enlace, vence);
    }

    private String firmar(long negocio, long id, long vence) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(claveFirma, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("exportacion:" + negocio + ":" + id + ":" + vence).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Entrega el archivo con un enlace firmado y vigente: sin sesión, como un enlace prefirmado de S3. Cualquier falla es el mismo error. */
    public byte[] descargar(long negocio, long id, long vence, String firma) {
        boolean firmaOk = firma != null && MessageDigest.isEqual(firmar(negocio, id, vence).getBytes(StandardCharsets.UTF_8), firma.getBytes(StandardCharsets.UTF_8));
        if (!firmaOk || vence < reloj.instant().getEpochSecond()) {
            throw new ErrorNegocio(CodigoError.ENLACE_INVALIDO);
        }
        var f = jdbc.sql("SELECT clave_objeto, expira_en FROM exportacion WHERE negocio_id = :n AND id = :id AND estado = 'LISTA'").param("n", negocio).param("id", id)
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getTimestamp(2).toInstant()}).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.ENLACE_INVALIDO));
        byte[] contenido = ((Instant) f[1]).isAfter(reloj.instant()) ? almacen.leer((String) f[0]) : null;
        if (contenido == null) {
            throw new ErrorNegocio(CodigoError.ENLACE_INVALIDO);
        }
        return contenido;
    }

    // ---- Mantenimiento (§9.4) ----

    /** Borra los archivos vencidos y da por fallidas las solicitudes que se quedaron en curso (el servicio se reinició a medias). */
    @Scheduled(cron = "${stockapp.exportaciones.purga-cron:0 15 3 * * *}")
    public void purgar() {
        Instant ahora = reloj.instant();
        var vencidas = jdbc.sql("SELECT negocio_id, id, clave_objeto FROM exportacion WHERE estado = 'LISTA' AND expira_en <= :t").param("t", java.sql.Timestamp.from(ahora))
                .query((rs, i) -> new Object[] {rs.getLong(1), rs.getLong(2), rs.getString(3)}).list();
        for (Object[] v : vencidas) {
            almacen.borrar((String) v[2]);
            tx.executeWithoutResult(s -> jdbc.sql("UPDATE exportacion SET estado = 'PURGADA', clave_objeto = NULL WHERE negocio_id = :n AND id = :id AND estado = 'LISTA'")
                    .param("n", v[0]).param("id", v[1]).update());
        }
        tx.executeWithoutResult(s -> jdbc.sql("UPDATE exportacion SET estado = 'FALLIDA', motivo_falla = 'Se interrumpió. Inténtalo de nuevo.' WHERE estado = 'PENDIENTE' AND solicitada_en < :t")
                .param("t", java.sql.Timestamp.from(ahora.minus(Duration.ofHours(1)))).update());
    }
}
