package ec.stockapp.kerneldatos.almacen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Almacén en el sistema de archivos: para desarrollo y pruebas, o un volumen compartido. Rechaza claves que se salgan de su carpeta. */
public class AlmacenLocal implements AlmacenObjetos {

    private final Path raiz;

    public AlmacenLocal(Path raiz) {
        this.raiz = raiz.toAbsolutePath().normalize();
    }

    private Path ruta(String clave) {
        Path p = raiz.resolve(clave).normalize();
        if (!p.startsWith(raiz) || p.equals(raiz)) {
            throw new IllegalArgumentException("Clave de objeto no válida");
        }
        return p;
    }

    @Override
    public void guardar(String clave, byte[] contenido) {
        try {
            Path destino = ruta(clave);
            Files.createDirectories(destino.getParent());
            Path temporal = Files.createTempFile(destino.getParent(), ".subiendo-", ".tmp");
            Files.write(temporal, contenido);
            Files.move(temporal, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public byte[] leer(String clave) {
        try {
            return Files.readAllBytes(ruta(clave));
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void borrar(String clave) {
        try {
            Files.deleteIfExists(ruta(clave));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
