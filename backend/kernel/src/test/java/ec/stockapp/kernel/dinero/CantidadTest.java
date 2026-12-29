package ec.stockapp.kernel.dinero;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CantidadTest {

    @Test
    void convierteUnaPresentacionAUnidadBase() {
        // 2 quintales de 100 libras cada uno
        assertThat(Cantidad.de("2").porEquivalencia(Cantidad.de("100"))).isEqualTo(Cantidad.de("200"));
        assertThat(Cantidad.de("0.5").porEquivalencia(Cantidad.de("100"))).isEqualTo(Cantidad.de("50"));
    }

    @Test
    void puedeSerNegativaComoDiferenciaDeUnConteo() {
        Cantidad diferencia = Cantidad.de("4").restar(Cantidad.de("10"));
        assertThat(diferencia.esNegativa()).isTrue();
        assertThat(diferencia).isEqualTo(Cantidad.de("-6"));
    }

    @Test
    void elMinimoEligeLaMenor() {
        assertThat(Cantidad.de("10").minimo(Cantidad.de("15"))).isEqualTo(Cantidad.de("10"));
        assertThat(Cantidad.de("20").minimo(Cantidad.de("15"))).isEqualTo(Cantidad.de("15"));
    }

    @Test
    void sumaConDecimales() {
        assertThat(Cantidad.de("0.1").sumar(Cantidad.de("0.2")).comoTexto()).isEqualTo("0.30");
    }
}
