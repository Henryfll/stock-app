package ec.stockapp.inventarioventas.inventario;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Peticiones y respuestas del inventario. Sin el permiso de costos, {@code valor} no se envía. */
public final class Vistas {

    private Vistas() {
    }

    // ---------- Peticiones ----------

    /** Línea de entrada: el costo es por unidad ingresada (por la presentación si se eligió una). */
    public record LineaEntrada(Long productoId, Long presentacionId, BigDecimal cantidad, BigDecimal costo, String lote, LocalDate caducidad) {
    }

    public record Entrada(UUID operacionId, Long localId, String proveedor, List<LineaEntrada> lineas) {
    }

    public record LineaSalida(Long productoId, Long presentacionId, BigDecimal cantidad, Long loteId) {
    }

    public record Baja(UUID operacionId, Long localId, String motivo, List<LineaSalida> lineas) {
    }

    public record Transferencia(UUID operacionId, Long origenId, Long destinoId, List<LineaSalida> lineas) {
    }

    /** Costo real por unidad base de una entrada que quedó sin costo. */
    public record CompletarCosto(UUID operacionId, Long movimientoId, BigDecimal costoUnitario) {
    }

    // ---------- Respuestas ----------

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Movimiento(long id, String tipo, long productoId, long localId, long loteId, BigDecimal cantidad, BigDecimal valor, boolean sinCosto,
            Long parejaId, long usuarioId, String motivo, Instant fecha, BigDecimal saldo) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Documento(long id, UUID operacionId, String tipo, long localId, Long localDestinoId, String motivo, String proveedor, Instant creadoEn,
            List<Movimiento> movimientos) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PaginaKardex(List<Movimiento> items, Long siguiente) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SaldoLote(long localId, long loteId, String lote, LocalDate caducidad, boolean vencido, BigDecimal cantidad) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StockProducto(long productoId, String nombre, BigDecimal cantidadTotal, BigDecimal costoPromedio, BigDecimal valor, List<SaldoLote> saldos) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StockLocal(long productoId, String nombre, String unidad, BigDecimal cantidad, BigDecimal minimo, boolean bajoMinimo) {
    }

    public record Vencimiento(long productoId, String producto, long localId, long loteId, String lote, LocalDate caducidad, long diasRestantes,
            boolean vencido, BigDecimal cantidad) {
    }

    // ---------- Conteos ----------

    public record ConteoNuevo(Long localId, String nota) {
    }

    public record LineaConteo(Long productoId, Long presentacionId, Long loteId, BigDecimal cantidad, Boolean sumar) {
    }

    public record AprobarConteo(UUID operacionId) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DetalleConteo(long productoId, String producto, long loteId, String lote, BigDecimal contado, BigDecimal esperado, BigDecimal diferencia) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Conteo(long id, long localId, String estado, Instant horaCorte, String nota, Long documentoId, List<DetalleConteo> lineas) {
    }

    public record MinimoPeticion(Long productoId, Long localId, BigDecimal minimo) {
    }
}
