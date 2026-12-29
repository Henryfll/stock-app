package ec.stockapp.kernel.dinero;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Cantidad de stock con 2 decimales (regla 28), siempre en la unidad base del producto.
 * Puede ser negativa solo como diferencia (por ejemplo, el ajuste de un conteo).
 */
public record Cantidad(BigDecimal valor) implements Comparable<Cantidad> {

    public static final Cantidad CERO = new Cantidad(BigDecimal.ZERO);

    public Cantidad {
        Objects.requireNonNull(valor, "valor");
        valor = valor.setScale(2, RoundingMode.HALF_UP);
    }

    @JsonCreator
    public static Cantidad de(String texto) {
        return new Cantidad(Decimales.estricto(texto));
    }

    public static Cantidad de(BigDecimal valor) {
        return new Cantidad(valor);
    }

    public Cantidad sumar(Cantidad otra) {
        return new Cantidad(valor.add(otra.valor));
    }

    public Cantidad restar(Cantidad otra) {
        return new Cantidad(valor.subtract(otra.valor));
    }

    /** Convierte una cantidad en una presentación a la unidad base (por ejemplo, 2 quintales × 100 libras). */
    public Cantidad porEquivalencia(Cantidad equivalencia) {
        return new Cantidad(valor.multiply(equivalencia.valor));
    }

    public Cantidad minimo(Cantidad otra) {
        return compareTo(otra) <= 0 ? this : otra;
    }

    public boolean esCero() {
        return valor.signum() == 0;
    }

    public boolean esPositiva() {
        return valor.signum() > 0;
    }

    public boolean esNegativa() {
        return valor.signum() < 0;
    }

    @Override
    public int compareTo(Cantidad otra) {
        return valor.compareTo(otra.valor);
    }

    @JsonValue
    public String comoTexto() {
        return valor.toPlainString();
    }

    @Override
    public String toString() {
        return comoTexto();
    }
}
