package ec.stockapp.inventarioventas.venta;

import com.fasterxml.jackson.annotation.JsonInclude;
import ec.stockapp.inventarioventas.inventario.Vistas.Documento;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Peticiones y respuestas de ventas, devoluciones, anulaciones, clientes y panel. */
public final class VistasVentas {

    private VistasVentas() {
    }

    public static final String AVISO = "Este registro no reemplaza la factura ni la nota de venta.";

    // ---------- Peticiones ----------

    public record LineaVenta(Long productoId, Long presentacionId, BigDecimal cantidad, Long loteId, String descuentoTipo, BigDecimal descuento) {
    }

    public record NuevaVenta(UUID operacionId, Long localId, Long clienteId, Long formaPagoId, Boolean confirmaPrecioBajoCosto, List<LineaVenta> lineas) {
    }

    public record AnularVenta(UUID operacionId, String motivo) {
    }

    public record LineaDevuelta(Long ventaLineaId, BigDecimal cantidad) {
    }

    public record DevolucionCliente(UUID operacionId, Long ventaId, Boolean regresaAlStock, String motivo, List<LineaDevuelta> lineas) {
    }

    public record LineaProveedor(Long productoId, Long presentacionId, BigDecimal cantidad, Long loteId) {
    }

    public record DevolucionProveedor(UUID operacionId, Long localId, String proveedor, String motivo, List<LineaProveedor> lineas) {
    }

    public record DatosCliente(String nombre, String tipoIdentificacion, String identificacion, String correo, String telefono, String direccion) {
    }

    // ---------- Respuestas ----------

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LineaDeVenta(long id, long productoId, String producto, Long presentacionId, String presentacion, BigDecimal cantidad, BigDecimal cantidadBase,
            BigDecimal precioSinIva, String descuentoTipo, BigDecimal descuentoValor, BigDecimal descuento, BigDecimal base, BigDecimal tarifaPorcentaje, BigDecimal iva,
            BigDecimal total, BigDecimal costo, BigDecimal utilidad, BigDecimal devuelta) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Venta(long id, long numero, UUID operacionId, long localId, Long clienteId, String cliente, long formaPagoId, String formaPago, long vendedorId, BigDecimal subtotal,
            BigDecimal descuento, BigDecimal iva, BigDecimal total, BigDecimal costo, BigDecimal utilidad, Instant fecha, boolean anulada, Instant anuladaEn, String motivoAnulacion,
            BigDecimal devuelto, String aviso, List<LineaDeVenta> lineas) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ResumenVenta(long id, long numero, Instant fecha, long localId, String cliente, String formaPago, long vendedorId, BigDecimal total, boolean anulada, BigDecimal devuelto) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PaginaVentas(List<ResumenVenta> items, Long siguiente) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LineaDevolucion(Long ventaLineaId, long productoId, BigDecimal cantidad, BigDecimal base, BigDecimal iva, BigDecimal total) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Devolucion(long id, String tipo, Long ventaId, long localId, Boolean regresaAlStock, String motivo, String proveedor, Instant fecha, BigDecimal totalDevuelto,
            List<LineaDevolucion> lineas, Documento documento) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Cliente(long id, String nombre, String tipoIdentificacion, String identificacion, String correo, String telefono, String direccion, boolean activo,
            List<ResumenVenta> ventas, List<Devolucion> devoluciones) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Panel(LocalDateRango rango, Long localId, long ventas, BigDecimal vendido, BigDecimal subtotal, BigDecimal iva, long anuladas, BigDecimal anulado,
            BigDecimal devuelto, BigDecimal neto, BigDecimal utilidad, BigDecimal valorInventario, long productosBajoMinimo) {
    }

    public record LocalDateRango(java.time.LocalDate desde, java.time.LocalDate hasta) {
    }
}
