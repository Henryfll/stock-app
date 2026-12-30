package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Fallas inyectadas en la base a mitad de una operación: nada queda a medias y reintentar con la misma operación funciona.
 * Se simula con un disparador que falla (como lo haría un corte, un bloqueo o un disco lleno en ese punto).
 */
class FallasInyectadasIT extends BaseCatalogoIT {

    private void inyectar(String tabla) {
        jdbc.sql("CREATE OR REPLACE FUNCTION falla_inyectada() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'falla inyectada'; END $$").update();
        jdbc.sql("CREATE TRIGGER falla_inyectada BEFORE INSERT ON " + tabla + " FOR EACH ROW EXECUTE FUNCTION falla_inyectada()").update();
    }

    private void quitar(String tabla) {
        jdbc.sql("DROP TRIGGER IF EXISTS falla_inyectada ON " + tabla).update();
    }

    @AfterEach
    void limpiarFallas() {
        for (String t : new String[] {"venta_linea", "stock_inicial", "movimiento_kardex"}) {
            quitar(t);
        }
    }

    @Test
    void unaVentaQueFallaAMitadNoDejaNadaYElReintentoConLaMismaOperacionFunciona() {
        long p = producto(dueno(), "Resiste", "2.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        String vendedor = vendedor(local1());
        var operacion = java.util.UUID.randomUUID().toString();
        Map<String, Object> cuerpo = Map.of("operacionId", operacion, "localId", local1(), "formaPagoId", 1, "lineas", java.util.List.of(lv(p, 3)));

        inyectar("venta_linea");
        assertThat(http.post("/api/v1/ventas", vendedor, cuerpo).estado()).isGreaterThanOrEqualTo(500);
        assertThat(saldo(p, local1())).as("el stock no se movió").isEqualByComparingTo("10");
        assertThat(jdbc.sql("SELECT count(*) FROM venta").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM documento WHERE tipo = 'VENTA'").query(Long.class).single()).isZero();

        quitar("venta_linea");
        var reintento = http.post("/api/v1/ventas", vendedor, cuerpo);
        assertThat(reintento.estado()).isIn(200, 201);
        var otro = http.post("/api/v1/ventas", vendedor, cuerpo);
        assertThat(otro.cuerpo().get("id").asLong()).as("repetirla no vende dos veces").isEqualTo(reintento.cuerpo().get("id").asLong());
        assertThat(saldo(p, local1())).isEqualByComparingTo("7");
        cuadra();
    }

    @Test
    void unaEntradaQueFallaAlRegistrarElMovimientoNoSubeElSaldoNiElCosto() {
        long p = producto(dueno(), "Entrada rota", "2.00", 1);
        inyectar("movimiento_kardex");
        assertThat(entrada(dueno(), local1(), linea(p, 5, "1.00")).estado()).isGreaterThanOrEqualTo(500);
        assertThat(saldo(p, local1())).isEqualByComparingTo("0");
        assertThat(promedio(p)).isNull();
        quitar("movimiento_kardex");
        assertThat(entrada(dueno(), local1(), linea(p, 5, "1.00")).estado()).isIn(200, 201);
        assertThat(saldo(p, local1())).isEqualByComparingTo("5");
        assertThat(promedio(p)).isEqualByComparingTo(new BigDecimal("1.00"));
        cuadra();
    }

    @Test
    void unaCargaConExcelQueFallaAlCargarElStockNoDejaProductosNiCategoriasYSePuedeReconfirmar() throws Exception {
        String local = jdbc.sql("SELECT nombre FROM local WHERE negocio_id = 1 ORDER BY id LIMIT 1").query(String.class).single();
        byte[] archivo = CargaExcelIT.excel(CargaExcelIT.f("Nuevo", "1.00", "IVA 15 %", "0.50", "NUE1", "", "Categoría nueva", "", local, "5"));
        var v = http.subir("/api/v1/cargas", dueno(), "c.xlsx", archivo).cuerpo();
        long id = v.get("id").asLong();

        inyectar("stock_inicial");
        assertThat(http.post("/api/v1/cargas/" + id + "/confirmar", dueno(), null).estado()).isGreaterThanOrEqualTo(500);
        assertThat(jdbc.sql("SELECT count(*) FROM producto").query(Long.class).single()).as("el producto no quedó").isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM categoria WHERE nombre = 'Categoría nueva'").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM documento").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT estado FROM carga_excel WHERE id = :id").param("id", id).query(String.class).single()).isEqualTo("VALIDADA");

        quitar("stock_inicial");
        assertThat(http.post("/api/v1/cargas/" + id + "/confirmar", dueno(), null).estado()).isEqualTo(200);
        assertThat(jdbc.sql("SELECT count(*) FROM producto").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT sum(cantidad) FROM saldo").query(BigDecimal.class).single()).isEqualByComparingTo("5");
        cuadra();
    }
}
