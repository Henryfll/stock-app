package ec.stockapp.inventarioventas.venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.kernel.errores.ErrorNegocio;
import java.math.BigDecimal;
import java.util.Random;
import org.junit.jupiter.api.Test;

class CalculoVentaTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @Test
    void elIvaSeCalculaSobreElValorYaDescontadoYSeRedondeaAlCentavo() {
        var l = CalculoVenta.calcular(d("0.99"), d("3"), "PORCENTAJE", d("10"), d("15"));
        assertThat(l.bruto()).isEqualByComparingTo("2.97");
        assertThat(l.descuento()).as("0,297 → 0,30").isEqualByComparingTo("0.30");
        assertThat(l.base()).isEqualByComparingTo("2.67");
        assertThat(l.iva()).as("0,4005 → 0,40").isEqualByComparingTo("0.40");
        assertThat(l.total()).isEqualByComparingTo("3.07");
    }

    @Test
    void sinDescuentoYConIvaCero() {
        var l = CalculoVenta.calcular(d("10.00"), d("2"), null, null, d("0"));
        assertThat(l.base()).isEqualByComparingTo("20.00");
        assertThat(l.iva()).isEqualByComparingTo("0.00");
        assertThat(l.total()).isEqualByComparingTo("20.00");
    }

    @Test
    void elDescuentoEnMontoSeRestaDelPrecioSinIva() {
        var l = CalculoVenta.calcular(d("10.00"), d("2"), "MONTO", d("5.00"), d("15"));
        assertThat(l.base()).isEqualByComparingTo("15.00");
        assertThat(l.iva()).isEqualByComparingTo("2.25");
    }

    @Test
    void elMedioCentavoSeRedondeaHaciaArriba() {
        assertThat(CalculoVenta.calcular(d("0.10"), d("1"), null, null, d("5")).iva()).as("0,005 → 0,01").isEqualByComparingTo("0.01");
        assertThat(CalculoVenta.calcular(d("0.30"), d("1"), null, null, d("15")).iva()).as("0,045 → 0,05").isEqualByComparingTo("0.05");
    }

    @Test
    void rechazaDescuentosInvalidos() {
        assertThatThrownBy(() -> CalculoVenta.calcular(d("1"), d("1"), "PORCENTAJE", d("100.01"), d("15"))).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> CalculoVenta.calcular(d("1"), d("1"), "MONTO", d("1.01"), d("15"))).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> CalculoVenta.calcular(d("1"), d("1"), "MONTO", d("-1"), d("15"))).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> CalculoVenta.calcular(d("1"), d("1"), "OTRO", d("1"), d("15"))).isInstanceOf(ErrorNegocio.class);
        assertThat(CalculoVenta.calcular(d("1"), d("1"), "PORCENTAJE", d("100"), d("15")).total()).as("100 % deja la línea en cero").isEqualByComparingTo("0.00");
    }

    /** Propiedades sobre miles de casos al azar: siempre cuadra al centavo y nunca hay valores negativos. */
    @Test
    void laLineaSiempreCuadraAlCentavo() {
        Random azar = new Random(7);
        String[] pcts = {"0", "5", "8", "12", "15"};
        for (int i = 0; i < 20_000; i++) {
            BigDecimal precio = BigDecimal.valueOf(azar.nextInt(100_000), 2);
            BigDecimal cantidad = BigDecimal.valueOf(1 + azar.nextInt(5000), 2);
            boolean porcentaje = azar.nextBoolean();
            BigDecimal bruto = precio.multiply(cantidad).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal valor = porcentaje ? BigDecimal.valueOf(azar.nextInt(10_001), 2) : bruto.multiply(BigDecimal.valueOf(azar.nextInt(101), 2)).setScale(2, java.math.RoundingMode.DOWN);
            var l = CalculoVenta.calcular(precio, cantidad, azar.nextInt(4) == 0 ? null : porcentaje ? "PORCENTAJE" : "MONTO", valor, d(pcts[azar.nextInt(pcts.length)]));
            assertThat(l.base()).isEqualByComparingTo(l.bruto().subtract(l.descuento()));
            assertThat(l.total()).isEqualByComparingTo(l.base().add(l.iva()));
            assertThat(l.base().signum()).isGreaterThanOrEqualTo(0);
            assertThat(l.iva().signum()).isGreaterThanOrEqualTo(0);
            assertThat(l.total().scale()).isEqualTo(2);
        }
    }
}
