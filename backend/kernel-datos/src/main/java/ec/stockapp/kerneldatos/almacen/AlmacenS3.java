package ec.stockapp.kerneldatos.almacen;

import java.net.URI;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/**
 * Almacén en S3 (o compatible, como MinIO en desarrollo). Las claves las genera el servidor; aquí además se rechazan las que intenten
 * salirse del prefijo. Guarda con cifrado en reposo del lado del servidor. Sin credenciales explícitas usa la cadena por defecto de AWS (rol del servicio).
 */
public class AlmacenS3 implements AlmacenObjetos {

    private final S3Client s3;
    private final String bucket;
    private final String prefijo;

    public AlmacenS3(S3Client s3, String bucket, String prefijo) {
        this.s3 = s3;
        this.bucket = bucket;
        this.prefijo = prefijo == null || prefijo.isBlank() ? "" : (prefijo.endsWith("/") ? prefijo : prefijo + "/");
    }

    /** {@code endpoint} y las credenciales son opcionales: solo se usan con MinIO u otro S3 compatible. */
    public static AlmacenS3 crear(String bucket, String region, String endpoint, String accessKey, String secretKey, String prefijo) {
        var b = S3Client.builder().httpClient(UrlConnectionHttpClient.create()).region(Region.of(region));
        if (endpoint != null && !endpoint.isBlank()) {
            b.endpointOverride(URI.create(endpoint)).serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
        }
        if (accessKey != null && !accessKey.isBlank()) {
            b.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)));
        }
        return new AlmacenS3(b.build(), bucket, prefijo);
    }

    private String clave(String clave) {
        if (clave == null || clave.isBlank() || clave.startsWith("/") || clave.contains("..") || clave.contains("\\") || clave.length() > 300) {
            throw new IllegalArgumentException("Clave de objeto no válida");
        }
        return prefijo + clave;
    }

    @Override
    public void guardar(String clave, byte[] contenido) {
        s3.putObject(PutObjectRequest.builder().bucket(bucket).key(clave(clave)).serverSideEncryption(ServerSideEncryption.AES256).build(), RequestBody.fromBytes(contenido));
    }

    @Override
    public byte[] leer(String clave) {
        try {
            return s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(clave(clave)).build()).asByteArray();
        } catch (NoSuchKeyException e) {
            return null;
        }
    }

    @Override
    public void borrar(String clave) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(clave(clave)).build());
    }
}
