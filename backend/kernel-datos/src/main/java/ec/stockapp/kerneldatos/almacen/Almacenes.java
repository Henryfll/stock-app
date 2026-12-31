package ec.stockapp.kerneldatos.almacen;

import java.nio.file.Path;

/** Elige el almacén según la configuración: S3 si hay bucket, y si no una carpeta local (desarrollo y pruebas). */
public final class Almacenes {

    private Almacenes() {
    }

    public static AlmacenObjetos crear(String bucket, String region, String endpoint, String accessKey, String secretKey, String prefijo, String directorioLocal) {
        if (bucket != null && !bucket.isBlank()) {
            return AlmacenS3.crear(bucket.trim(), region == null || region.isBlank() ? "us-east-1" : region.trim(), endpoint, accessKey, secretKey, prefijo);
        }
        return new AlmacenLocal(Path.of(directorioLocal));
    }
}
