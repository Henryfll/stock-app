package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

/** La parte de inventario de «Descargar mis datos»: todo lo del negocio pedido, nada de otros, y solo con token de servicio. */
class ExportacionIT extends BaseCatalogoIT {

    private Map<String, String> descomprimir(byte[] zip) throws Exception {
        Map<String, String> archivos = new TreeMap<>();
        try (var z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                archivos.put(e.getName(), new String(z.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return archivos;
    }

    @Test
    void exportaUnCsvPorEntidadSoloDelNegocioPedido() throws Exception {
        long mio = producto(dueno(), "=1+1", "2.50", 1);
        producto(dueno(OTRO), "Producto del otro negocio", "9.99", 1);
        entrada(dueno(), local1(), linea(mio, "10", "1.00"));

        var r = http.internoBinario("/internal/exportacion", http.servicio("exportacion"), Map.of("negocioId", NEGOCIO));
        assertThat(r.estado()).isEqualTo(200);
        assertThat(r.tipo()).contains("application/zip");
        Map<String, String> archivos = descomprimir(r.bytes());
        assertThat(archivos.keySet()).contains("producto.csv", "saldo.csv", "movimiento_kardex.csv", "venta.csv", "cliente.csv", "codigo_barras.csv", "local.csv");
        assertThat(archivos.get("producto.csv")).contains("id,").contains("2.50");
        assertThat(archivos.get("producto.csv")).as("la fórmula queda neutralizada").contains(",'=1+1,").doesNotContain(",=1+1,");
        assertThat(String.join("\n", archivos.values())).doesNotContain("Producto del otro negocio");
        assertThat(archivos.get("movimiento_kardex.csv").lines().count()).as("encabezado + una entrada").isEqualTo(2);
        assertThat(archivos.get("producto.csv")).startsWith("\uFEFF");
        assertThat(archivos.keySet()).doesNotContain("evento_salida.csv", "evento_procesado.csv", "carga_excel.csv");
    }

    @Test
    void soloLoPideOtroServicioConElPermisoDeExportar() throws Exception {
        assertThat(http.internoBinario("/internal/exportacion", null, Map.of("negocioId", NEGOCIO)).estado()).isEqualTo(401);
        assertThat(http.internoBinario("/internal/exportacion", http.servicio("eventos"), Map.of("negocioId", NEGOCIO)).estado()).isEqualTo(403);
        assertThat(http.internoBinario("/internal/exportacion", http.servicio("exportacion"), Map.of("negocioId", 0)).estado()).isEqualTo(400);
        assertThat(http.internoBinario("/internal/exportacion", dueno(), Map.of("negocioId", NEGOCIO)).estado()).as("un token de usuario no sirve").isEqualTo(401);
    }
}
