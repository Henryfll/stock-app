package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Las métricas que vigilan la salud del servicio: bandeja de salida y rutas HTTP, sin exigir sesión de usuario (red privada). */
class ObservabilidadIT extends BaseCatalogoIT {

    private String metricas() {
        var r = http.descargar("/actuator/prometheus", null);
        assertThat(r.estado()).isEqualTo(200);
        return new String(r.bytes(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private double valor(String texto, String metrica) {
        return texto.lines().filter(l -> l.startsWith(metrica + " ") || l.startsWith(metrica + "{")).mapToDouble(l -> Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1))).findFirst().orElse(-1);
    }

    @Test
    void laBandejaDeSalidaExponeCuantosEventosEsperanYDesdeHaceCuanto() {
        jdbc.sql("DELETE FROM evento_salida").update();
        assertThat(valor(metricas(), "stockapp_bandeja_pendientes")).isZero();
        assertThat(valor(metricas(), "stockapp_bandeja_antiguedad_seconds")).isZero();

        producto(dueno(), "Genera eventos", "1.00", 1);
        jdbc.sql("UPDATE evento_salida SET creado_en = now() - interval '90 seconds', intentos = 2 WHERE publicado_en IS NULL").update();
        String m = metricas();
        assertThat(valor(m, "stockapp_bandeja_pendientes")).isPositive();
        assertThat(valor(m, "stockapp_bandeja_antiguedad_seconds")).isGreaterThanOrEqualTo(89);
        assertThat(valor(m, "stockapp_bandeja_con_error")).isPositive();
    }

    @Test
    void laLatenciaPorRutaSeRegistra() {
        http.get("/api/v1/tarifas-iva", dueno());
        assertThat(metricas()).contains("http_server_requests_seconds_count");
    }
}
