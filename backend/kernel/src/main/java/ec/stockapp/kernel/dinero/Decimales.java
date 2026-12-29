package ec.stockapp.kernel.dinero;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.math.BigDecimal;

final class Decimales {

    private Decimales() {
    }

    /** Convierte texto decimal ("12.50"); rechaza formatos raros y más de 2 decimales significativos. */
    static BigDecimal estricto(String texto) {
        if (texto == null || !texto.matches("-?\\d+(\\.\\d+)?")) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El valor debe ser un número decimal, por ejemplo 12.50.");
        }
        BigDecimal valor = new BigDecimal(texto);
        if (valor.stripTrailingZeros().scale() > 2) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El valor admite como máximo 2 decimales.");
        }
        return valor;
    }
}
