package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.contratos.eventos.SobreEvento;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** La copia local de las tarifas de IVA y el reemplazo de una tarifa que deja de regir (regla 23). */
class TarifasIT extends BaseCatalogoIT {

    private static SobreEvento tarifa(String tipo, long id, String nombre, String clase, double pct, boolean activa, Long reemplazo, long version) {
        String reemplazoJson = reemplazo == null ? "null" : reemplazo.toString();
        return SobreEvento.nuevo(tipo, null, Instant.now(), version, "{\"id\":" + id + ",\"nombre\":\"" + nombre + "\",\"clase\":\"" + clase + "\",\"porcentaje\":" + pct
                + ",\"rigeDesde\":\"2024-04-01\",\"activa\":" + activa + ",\"reemplazadaPor\":" + reemplazoJson + "}");
    }

    @Test
    void unaTarifaNuevaApareceEnLaListaDeVigentes() {
        var e = tarifa("TarifaIvaCambiada", 10, "IVA 8 %", "GRAVADA", 8, true, null, 1);
        assertThat(http.interno("/internal/eventos", http.servicio("eventos"), e).cuerpo().get("aplicado").asBoolean()).isTrue();
        assertThat(http.get("/api/v1/tarifas-iva", dueno()).cuerpo().findValuesAsString("nombre")).contains("IVA 8 %", "IVA 15 %", "IVA 0 %").doesNotContain("IVA futuro");
    }

    @Test
    void unEventoRepetidoOAtrasadoNoCambiaNada() {
        var nueva = tarifa("TarifaIvaCambiada", 1, "IVA 15 % (nuevo nombre)", "GRAVADA", 15, true, null, 5);
        assertThat(http.interno("/internal/eventos", http.servicio("eventos"), nueva).cuerpo().get("aplicado").asBoolean()).isTrue();
        assertThat(http.interno("/internal/eventos", http.servicio("eventos"), nueva).cuerpo().get("aplicado").asBoolean()).as("mismo evento").isFalse();

        var vieja = tarifa("TarifaIvaCambiada", 1, "Nombre viejo", "GRAVADA", 15, true, null, 3);
        http.interno("/internal/eventos", http.servicio("eventos"), vieja);
        assertThat(jdbc.sql("SELECT nombre FROM tarifa_iva_ref WHERE id = 1").query(String.class).single()).isEqualTo("IVA 15 % (nuevo nombre)");
    }

    @Test
    void alDejarDeRegirUnaTarifaSusProductosPasanALaReemplazanteConElMismoPrecioSinIva() {
        long conDoce = producto(dueno(), "Producto con IVA 12", "100.00", 3);
        long conQuince = producto(dueno(OTRO), "Producto de otro negocio con IVA 12", "10.00", 3);
        long sinCambio = producto(dueno(), "Producto con IVA 15", "100.00", 1);
        assertThat(http.get("/api/v1/productos/" + conDoce, dueno()).cuerpo().get("precioFinal").decimalValue()).isEqualByComparingTo("112.00");

        var reemplazo = tarifa("TarifaIvaReemplazada", 3, "IVA 12 %", "GRAVADA", 12, false, 1L, 2);
        assertThat(http.interno("/internal/eventos", http.servicio("eventos"), reemplazo).cuerpo().get("aplicado").asBoolean()).isTrue();

        var movido = http.get("/api/v1/productos/" + conDoce, dueno()).cuerpo();
        assertThat(movido.get("tarifaIvaId").asLong()).isEqualTo(1);
        assertThat(movido.get("precioSinIva").decimalValue()).as("el precio sin IVA se mantiene").isEqualByComparingTo("100.00");
        assertThat(movido.get("precioFinal").decimalValue()).as("el final se recalcula").isEqualByComparingTo("115.00");
        assertThat(http.get("/api/v1/productos/" + conQuince, dueno(OTRO)).cuerpo().get("tarifaIvaId").asLong()).as("en todos los negocios").isEqualTo(1);
        assertThat(http.get("/api/v1/productos/" + sinCambio, dueno()).cuerpo().get("version").asLong()).as("los demás no se tocan").isEqualTo(1);
        assertThat(http.get("/api/v1/tarifas-iva", dueno()).cuerpo().findValuesAsString("nombre")).doesNotContain("IVA 12 %");
        assertThat(http.post("/api/v1/productos", dueno(), Map.of("nombre", "Nuevo", "precioSinIva", 1, "tarifaIvaId", 3)).estado()).as("no se asigna una tarifa que ya no rige").isEqualTo(400);
    }

    @Test
    void soloUnServicioAutorizadoEntregaEventosYSoloLosQueEsteServicioConsume() {
        var e = tarifa("TarifaIvaCambiada", 20, "X", "GRAVADA", 5, true, null, 1);
        assertThat(http.interno("/internal/eventos", null, e).estado()).isEqualTo(401);
        assertThat(http.interno("/internal/eventos", http.servicio("altas"), e).estado()).isEqualTo(403);
        assertThat(http.interno("/internal/eventos", http.servicio("eventos"), SobreEvento.nuevo("NegocioEstadoCambiado", 1L, Instant.now(), 1, "{}")).estado()).isEqualTo(400);
        assertThat(jdbc.sql("SELECT count(*) FROM tarifa_iva_ref WHERE id = 20").query(Long.class).single()).isZero();
    }

    @org.junit.jupiter.api.Test
    void elImpactoDeUnaTarifaCuentaProductosVivosYNegociosDistintos() {
        producto(dueno(), "A", "10.00", 3);
        producto(dueno(), "B", "10.00", 3);
        producto(dueno(OTRO), "C", "10.00", 3);
        long borrado = producto(dueno(), "D", "10.00", 3);
        jdbc.sql("UPDATE producto SET eliminado = true, eliminado_en = now() WHERE producto.id = :i AND negocio_id = 1").param("i", borrado).update();
        producto(dueno(), "E", "10.00", 1);
        var r = http.interno("/internal/iva/impacto", http.servicio("iva-impacto"), java.util.Map.of("tarifaId", 3));
        assertThat(r.estado()).isEqualTo(200);
        assertThat(r.cuerpo().get("productos").asLong()).isEqualTo(3);
        assertThat(r.cuerpo().get("negocios").asLong()).isEqualTo(2);
    }
}
