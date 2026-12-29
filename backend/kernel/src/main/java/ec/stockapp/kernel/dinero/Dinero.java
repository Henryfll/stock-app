package ec.stockapp.kernel.dinero;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Valor monetario en dólares con 2 decimales (regla 28). Nunca se usa {@code double}.
 * En JSON viaja como cadena decimal ("12.50").
 */
public record Dinero(BigDecimal valor) implements Comparable<Dinero> {

    public static final Dinero CERO = new Dinero(BigDecimal.ZERO);

    public Dinero {
        Objects.requireNonNull(valor, "valor");
        valor = valor.setScale(2, RoundingMode.HALF_UP);
    }

    /** Interpreta texto de entrada del usuario; rechaza más de 2 decimales en lugar de redondear en silencio. */
    @JsonCreator
    public static Dinero de(String texto) {
        return new Dinero(Decimales.estricto(texto));
    }

    public static Dinero de(BigDecimal valor) {
        return new Dinero(valor);
    }

    public Dinero sumar(Dinero otro) {
        return new Dinero(valor.add(otro.valor));
    }

    public Dinero restar(Dinero otro) {
        return new Dinero(valor.subtract(otro.valor));
    }

    /** Valor de una cantidad a este precio, redondeado a 2 decimales. */
    public Dinero por(Cantidad cantidad) {
        return new Dinero(valor.multiply(cantidad.valor()));
    }

    /** Aplica una tasa en porcentaje (por ejemplo 15 para el 15 %), redondeada a 2 decimales. */
    public Dinero porcentaje(BigDecimal tasaPorcentaje) {
        return new Dinero(valor.multiply(tasaPorcentaje).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
    }

    /** Divide entre una cantidad (por ejemplo para el costo por unidad), con 2 decimales. */
    public Dinero entre(Cantidad cantidad) {
        if (cantidad.esCero()) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "No se puede dividir entre cero.");
        }
        return new Dinero(valor.divide(cantidad.valor(), 2, RoundingMode.HALF_UP));
    }

    public boolean esCero() {
        return valor.signum() == 0;
    }

    public boolean esNegativo() {
        return valor.signum() < 0;
    }

    @Override
    public int compareTo(Dinero otro) {
        return valor.compareTo(otro.valor);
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
