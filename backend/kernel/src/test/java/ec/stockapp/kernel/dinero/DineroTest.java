package ec.stockapp.kernel.dinero;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DineroTest {

    @Test
    void siempreTieneDosDecimales() {
        assertThat(Dinero.de("12").comoTexto()).isEqualTo("12.00");
        assertThat(Dinero.de("12.5").comoTexto()).isEqualTo("12.50");
        assertThat(Dinero.de(new BigDecimal("0.125")).comoTexto()).isEqualTo("0.13");
    }

    @Test
    void rechazaEntradaConMasDeDosDecimalesEnVezDeRedondear() {
        assertThatThrownBy(() -> Dinero.de("1.234"))
                .isInstanceOfSatisfying(ErrorNegocio.class, e -> assertThat(e.codigo()).isEqualTo(CodigoError.VALOR_INVALIDO));
        assertThat(Dinero.de("1.230").comoTexto()).isEqualTo("1.23");
    }

    @Test
    void rechazaTextoQueNoEsUnNumeroDecimal() {
        assertThatThrownBy(() -> Dinero.de("abc")).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> Dinero.de("1,50")).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> Dinero.de((String) null)).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> Dinero.de("1e3")).isInstanceOf(ErrorNegocio.class);
    }

    @Test
    void sumaYRestaSonExactas() {
        assertThat(Dinero.de("0.10").sumar(Dinero.de("0.20"))).isEqualTo(Dinero.de("0.30"));
        assertThat(Dinero.de("1.00").restar(Dinero.de("1.01")).esNegativo()).isTrue();
    }

    @Test
    void valoraUnaCantidadRedondeandoMediaHaciaArriba() {
        // 0,333 no es representable, pero 3,33 por 0,50 = 1,665 -> 1,67
        assertThat(Dinero.de("3.33").por(Cantidad.de("0.50"))).isEqualTo(Dinero.de("1.67"));
    }

    @Test
    void calculaElIvaPorLineaYLaSumaDeLineasYaRedondeadasEsElTotal() {
        // Regla 12: el IVA se redondea por línea y el total es la suma de líneas redondeadas.
        Dinero lineaA = Dinero.de("1.99");
        Dinero lineaB = Dinero.de("1.99");
        Dinero ivaA = lineaA.porcentaje(new BigDecimal("15"));
        Dinero ivaB = lineaB.porcentaje(new BigDecimal("15"));
        assertThat(ivaA).isEqualTo(Dinero.de("0.30"));
        assertThat(ivaA.sumar(ivaB)).isEqualTo(Dinero.de("0.60"));
        // sin redondeo por línea daría 0,5970 -> 0,60 por casualidad; con 1,01 las diferencias aparecen
        assertThat(Dinero.de("1.01").porcentaje(new BigDecimal("15"))).isEqualTo(Dinero.de("0.15"));
    }

    @Test
    void divideEntreUnaCantidadYRechazaElCero() {
        assertThat(Dinero.de("10.00").entre(Cantidad.de("3"))).isEqualTo(Dinero.de("3.33"));
        assertThatThrownBy(() -> Dinero.de("1").entre(Cantidad.CERO)).isInstanceOf(ErrorNegocio.class);
    }

    @Test
    void comparaPorValorSinImportarLaEscalaOriginal() {
        assertThat(Dinero.de("2")).isEqualByComparingTo(Dinero.de("2.00"));
        assertThat(Dinero.de("2")).isEqualTo(Dinero.de("2.00"));
    }
}
