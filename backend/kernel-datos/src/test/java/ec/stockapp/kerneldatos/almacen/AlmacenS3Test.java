package ec.stockapp.kerneldatos.almacen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

class AlmacenS3Test {

    private final S3Client s3 = mock(S3Client.class);
    private final AlmacenS3 almacen = new AlmacenS3(s3, "bucket", "prod");

    @Test
    void guardaConPrefijoYCifradoEnReposo() {
        almacen.guardar("fotos/1/a.jpg", new byte[] {1, 2, 3});
        var captor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(captor.capture(), any(RequestBody.class));
        assertThat(captor.getValue().bucket()).isEqualTo("bucket");
        assertThat(captor.getValue().key()).isEqualTo("prod/fotos/1/a.jpg");
        assertThat(captor.getValue().serverSideEncryption()).isEqualTo(ServerSideEncryption.AES256);
    }

    @Test
    void leeBorraYDevuelveNuloSiNoExiste() {
        when(s3.getObjectAsBytes(any(GetObjectRequest.class))).thenReturn(ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), new byte[] {9}));
        assertThat(almacen.leer("x/y")).containsExactly(9);
        almacen.borrar("x/y");
        var captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3).deleteObject(captor.capture());
        assertThat(captor.getValue().key()).isEqualTo("prod/x/y");
        when(s3.getObjectAsBytes(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().build());
        assertThat(almacen.leer("no/existe")).isNull();
    }

    @Test
    void rechazaClavesQueSeSalenDelPrefijo() {
        for (String mala : new String[] {"../otro", "/abs", "a/../../b", "a\\b", "", null}) {
            assertThatThrownBy(() -> almacen.guardar(mala, new byte[] {1})).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void sinBucketSeUsaLaCarpetaLocal() {
        assertThat(Almacenes.crear("", "us-east-1", null, null, null, null, Path.of("target/almacen-prueba").toString())).isInstanceOf(AlmacenLocal.class);
        assertThat(Almacenes.crear("mi-bucket", "us-east-1", "http://localhost:9000", "k", "s", "p", "x")).isInstanceOf(AlmacenS3.class);
    }
}
