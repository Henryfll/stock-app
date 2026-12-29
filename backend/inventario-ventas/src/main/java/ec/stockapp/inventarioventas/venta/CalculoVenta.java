package ec.stockapp.inventarioventas.venta;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Cálculo de una línea de venta (regla 12, sección 8.2). Función pura: el descuento se aplica al precio sin IVA y el IVA se
 * calcula sobre el valor ya descontado, redondeado al centavo en cada línea; el total del documento es la suma de líneas ya
 * redondeadas, así que nunca difiere de ellas.
 */
public final class CalculoVenta {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    private CalculoVenta() {
    }

    public record Linea(BigDecimal bruto, BigDecimal descuento, BigDecimal base, BigDecimal iva, BigDecimal total) {
    }

    /**
     * @param tipoDescuento {@code PORCENTAJE}, {@code MONTO} o nulo (sin descuento)
     * @param porcentajeIva porcentaje de la tarifa vigente (por ejemplo 15.00)
     */
    public static Linea calcular(BigDecimal precioSinIva, BigDecimal cantidad, String tipoDescuento, BigDecimal valorDescuento, BigDecimal porcentajeIva) {
        BigDecimal bruto = precioSinIva.multiply(cantidad).setScale(2, RoundingMode.HALF_UP);
        BigDecimal descuento = BigDecimal.ZERO.setScale(2);
        if (tipoDescuento != null) {
            if (valorDescuento == null || valorDescuento.signum() < 0) {
                throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El descuento no puede ser negativo.");
            }
            descuento = switch (tipoDescuento) {
                case "PORCENTAJE" -> {
                    if (valorDescuento.compareTo(CIEN) > 0) {
                        throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El descuento no puede pasar de 100 %.");
                    }
                    yield bruto.multiply(valorDescuento).divide(CIEN, 2, RoundingMode.HALF_UP);
                }
                case "MONTO" -> valorDescuento.setScale(2, RoundingMode.UNNECESSARY);
                default -> throw new ErrorNegocio(CodigoError.VALIDACION, "El tipo de descuento debe ser PORCENTAJE o MONTO.");
            };
            if (descuento.compareTo(bruto) > 0) {
                throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El descuento no puede ser mayor que el valor de la línea.");
            }
        }
        BigDecimal base = bruto.subtract(descuento);
        BigDecimal iva = base.multiply(porcentajeIva).divide(CIEN, 2, RoundingMode.HALF_UP);
        return new Linea(bruto, descuento, base, iva, base.add(iva));
    }
}
