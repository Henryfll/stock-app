package ec.stockapp.inventarioventas.foto;

import static ec.stockapp.inventarioventas.comun.Contexto.exigir;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Foto del producto (RF-18). Se acepta solo lo que los bytes demuestran ser JPEG, PNG o WebP de hasta 2 MB; el nombre y el tipo
 * que declara el cliente no cuentan. La clave del archivo la genera el servidor. Va a una carpeta local hasta que haya credenciales de S3.
 */
@Service
public class ServicioFotos {

    public static final int MAX_BYTES = 2 * 1024 * 1024;

    public record Foto(byte[] bytes, String tipo) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final Path raiz;

    public ServicioFotos(JdbcClient jdbc, Clock reloj, @Value("${stockapp.fotos.directorio:./datos-fotos}") String directorio) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.raiz = Path.of(directorio).toAbsolutePath().normalize();
    }

    /** Devuelve el tipo y la extensión según los bytes, o {@code null} si no es una imagen admitida. */
    static String[] detectar(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return new String[] {"image/jpeg", "jpg"};
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G' && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return new String[] {"image/png", "png"};
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return new String[] {"image/webp", "webp"};
        }
        return null;
    }

    private Path ruta(String clave) {
        Path p = raiz.resolve(clave).normalize();
        if (!p.startsWith(raiz)) {
            throw new IllegalArgumentException("Clave de foto no válida");
        }
        return p;
    }

    @Transactional
    public String subir(long negocio, long producto, byte[] bytes) {
        exigir(Permiso.GESTIONAR_PRODUCTOS);
        if (bytes == null || bytes.length == 0) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Elige una foto.");
        }
        if (bytes.length > MAX_BYTES) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La foto pesa más de 2 MB.");
        }
        String[] tipo = detectar(bytes);
        if (tipo == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La foto debe ser JPEG, PNG o WebP.");
        }
        String anterior = jdbc.sql("SELECT foto_clave FROM producto WHERE negocio_id = :n AND id = :id AND NOT eliminado FOR UPDATE").param("n", negocio).param("id", producto)
                .query((rs, i) -> rs.getString(1) == null ? "" : rs.getString(1)).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        String clave = "fotos/" + negocio + "/" + UUID.randomUUID() + "." + tipo[1];
        try {
            Path destino = ruta(clave);
            Files.createDirectories(destino.getParent());
            Path temporal = Files.createTempFile(destino.getParent(), ".subiendo-", ".tmp");
            Files.write(temporal, bytes);
            Files.move(temporal, destino, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        jdbc.sql("UPDATE producto SET foto_clave = :k, version_objeto = version_objeto + 1, actualizado_en = :t WHERE negocio_id = :n AND id = :id").param("k", clave)
                .param("t", java.sql.Timestamp.from(reloj.instant())).param("n", negocio).param("id", producto).update();
        borrarArchivo(anterior);
        return clave;
    }

    @Transactional
    public void quitar(long negocio, long producto) {
        exigir(Permiso.GESTIONAR_PRODUCTOS);
        String anterior = jdbc.sql("SELECT foto_clave FROM producto WHERE negocio_id = :n AND id = :id AND NOT eliminado FOR UPDATE").param("n", negocio).param("id", producto)
                .query((rs, i) -> rs.getString(1) == null ? "" : rs.getString(1)).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        jdbc.sql("UPDATE producto SET foto_clave = NULL, version_objeto = version_objeto + 1, actualizado_en = :t WHERE negocio_id = :n AND id = :id").param("t", java.sql.Timestamp.from(reloj.instant()))
                .param("n", negocio).param("id", producto).update();
        borrarArchivo(anterior);
    }

    @Transactional(readOnly = true)
    public Foto ver(long negocio, long producto) {
        String clave = jdbc.sql("SELECT foto_clave FROM producto WHERE negocio_id = :n AND id = :id AND NOT eliminado").param("n", negocio).param("id", producto)
                .query((rs, i) -> rs.getString(1) == null ? "" : rs.getString(1)).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        // La clave guardada solo la escribe este servicio, pero se exige que sea del negocio antes de tocar el disco.
        if (clave.isEmpty() || !clave.startsWith("fotos/" + negocio + "/")) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        try {
            byte[] bytes = Files.readAllBytes(ruta(clave));
            String[] tipo = detectar(bytes);
            return new Foto(bytes, tipo == null ? "application/octet-stream" : tipo[0]);
        } catch (NoSuchFileException e) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void borrarArchivo(String clave) {
        if (clave == null || clave.isEmpty()) {
            return;
        }
        try {
            Files.deleteIfExists(ruta(clave));
        } catch (IOException | IllegalArgumentException e) {
            // el archivo huérfano lo limpiará el mantenimiento; no se falla la operación por eso
        }
    }
}
