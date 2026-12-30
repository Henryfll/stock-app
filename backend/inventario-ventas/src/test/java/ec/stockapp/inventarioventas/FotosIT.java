package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Foto del producto: solo imágenes reales y pequeñas, solo del propio negocio, y el archivo viejo no queda huérfano. */
class FotosIT extends BaseCatalogoIT {

    static byte[] png() {
        byte[] b = new byte[64];
        byte[] firma = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(firma, 0, b, 0, firma.length);
        return b;
    }

    static byte[] jpeg() {
        byte[] b = new byte[64];
        b[0] = (byte) 0xFF;
        b[1] = (byte) 0xD8;
        b[2] = (byte) 0xFF;
        return b;
    }

    private ec.stockapp.inventarioventas.soporte.Cliente.Respuesta subir(long producto, String token, String nombre, byte[] bytes) {
        return http.llamarMultipart(org.springframework.http.HttpMethod.PUT, "/api/v1/productos/" + producto + "/foto", token, nombre, bytes);
    }

    @Test
    void subeVeYQuitaLaFoto() {
        long p = producto(dueno(), "Con foto", "1.00", 1);
        var r = subir(p, dueno(), "mia.png", png());
        assertThat(r.estado()).isEqualTo(200);
        assertThat(r.cuerpo().get("fotoClave").asString()).startsWith("fotos/1/").endsWith(".png");
        var ver = http.descargar("/api/v1/productos/" + p + "/foto", dueno());
        assertThat(ver.estado()).isEqualTo(200);
        assertThat(ver.tipo()).isEqualTo("image/png");
        assertThat(ver.bytes()).isEqualTo(png());
        assertThat(http.get("/api/v1/productos/" + p, dueno()).cuerpo().get("fotoClave").asString()).startsWith("fotos/1/");

        var reemplazo = subir(p, dueno(), "otra.jpg", jpeg());
        assertThat(reemplazo.cuerpo().get("fotoClave").asString()).endsWith(".jpg");
        assertThat(http.descargar("/api/v1/productos/" + p + "/foto", dueno()).tipo()).isEqualTo("image/jpeg");

        assertThat(http.delete("/api/v1/productos/" + p + "/foto", dueno()).estado()).isEqualTo(204);
        assertThat(http.descargar("/api/v1/productos/" + p + "/foto", dueno()).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/productos/" + p, dueno()).cuerpo().has("fotoClave")).isFalse();
    }

    @Test
    void rechazaLoQueNoEsUnaImagenAunqueSeLlameComoUna() {
        long p = producto(dueno(), "Sin foto", "1.00", 1);
        assertThat(subir(p, dueno(), "ataque.png", "<html><script>alert(1)</script></html>".getBytes()).estado()).isEqualTo(400);
        assertThat(subir(p, dueno(), "ataque.png", new byte[0]).estado()).isEqualTo(400);
        byte[] gif = Arrays.copyOf("GIF89a".getBytes(), 64);
        assertThat(subir(p, dueno(), "animada.png", gif).estado()).as("GIF no está admitido").isEqualTo(400);
        byte[] grande = Arrays.copyOf(png(), 2 * 1024 * 1024 + 1);
        assertThat(subir(p, dueno(), "grande.png", grande).estado()).isEqualTo(400);
        assertThat(http.get("/api/v1/productos/" + p, dueno()).cuerpo().has("fotoClave")).isFalse();
    }

    @Test
    void exigePermisoYNoCruzaNegocios() {
        long p = producto(dueno(), "Mío", "1.00", 1);
        assertThat(subir(p, con(NEGOCIO, "VER_STOCK"), "a.png", png()).estado()).isEqualTo(403);
        assertThat(subir(p, dueno(OTRO), "a.png", png()).estado()).as("otro negocio no encuentra el producto").isEqualTo(404);
        subir(p, dueno(), "a.png", png());
        assertThat(http.descargar("/api/v1/productos/" + p + "/foto", dueno(OTRO)).estado()).isEqualTo(404);
        assertThat(http.delete("/api/v1/productos/" + p + "/foto", dueno(OTRO)).estado()).isEqualTo(404);
    }
}
