package ec.stockapp.inventarioventas.producto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;

/** Lo que el API devuelve del catálogo. Sin el permiso de ver costos el campo {@code costo} no se envía. */
public final class Modelo {

    private Modelo() {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Producto(long id, String nombre, BigDecimal precioSinIva, long tarifaIvaId, BigDecimal tarifaIvaPorcentaje,
            BigDecimal precioFinal, BigDecimal costo, Long categoriaId, String categoria, long unidadId, String unidad, String fotoClave,
            boolean controlaLotes, BigDecimal stockMinimo, String codigoPrincipal, long version, List<Presentacion> presentaciones,
            List<Codigo> codigos) {
    }

    /** {@code precioPropio} es falso cuando el precio sale del de la unidad base por la equivalencia. */
    public record Presentacion(long id, String nombre, BigDecimal equivalencia, boolean paraCompra, boolean paraVenta,
            BigDecimal precioSinIva, boolean precioPropio, BigDecimal precioFinal, boolean activa, String codigoPrincipal) {
    }

    public record Codigo(long id, String codigo, Long presentacionId, boolean principal) {
    }

    /** Un código escaneado resuelto a su ítem vendible y a cuántas unidades base representa (RF-23). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ItemResuelto(String codigo, long productoId, Long presentacionId, String nombre, String presentacion,
            BigDecimal cantidadBase, String unidad, BigDecimal precioSinIva, BigDecimal tarifaIvaPorcentaje, BigDecimal precioFinal,
            boolean controlaLotes, BigDecimal costo) {
    }

    public record Tarifa(long id, String nombre, String clase, BigDecimal porcentaje) {
    }

    /** Datos editables de un producto; los que requieren un permiso propio solo se aceptan con él. */
    public record Datos(String nombre, BigDecimal precioSinIva, Long tarifaIvaId, BigDecimal costo, Long categoriaId, Long unidadId,
            String fotoClave, Boolean controlaLotes, BigDecimal stockMinimo, String codigo, List<String> codigosAdicionales, Long version) {
    }

    public record DatosPresentacion(String nombre, BigDecimal equivalencia, Boolean paraCompra, Boolean paraVenta, BigDecimal precioSinIva,
            String codigo) {
    }
}
