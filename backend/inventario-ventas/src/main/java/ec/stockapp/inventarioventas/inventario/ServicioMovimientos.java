package ec.stockapp.inventarioventas.inventario;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.exigir;
import static ec.stockapp.inventarioventas.comun.Contexto.importe;
import static ec.stockapp.inventarioventas.comun.Contexto.texto;
import static ec.stockapp.inventarioventas.comun.Contexto.tiene;

import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.inventario.Motor.Costo;
import ec.stockapp.inventarioventas.inventario.Motor.Toma;
import ec.stockapp.inventarioventas.inventario.Operaciones.Pres;
import ec.stockapp.inventarioventas.inventario.Operaciones.Prod;
import ec.stockapp.inventarioventas.inventario.Vistas.Baja;
import ec.stockapp.inventarioventas.inventario.Vistas.CompletarCosto;
import ec.stockapp.inventarioventas.inventario.Vistas.Documento;
import ec.stockapp.inventarioventas.inventario.Vistas.Entrada;
import ec.stockapp.inventarioventas.inventario.Vistas.LineaEntrada;
import ec.stockapp.inventarioventas.inventario.Vistas.LineaSalida;
import ec.stockapp.inventarioventas.inventario.Vistas.Movimiento;
import ec.stockapp.inventarioventas.inventario.Vistas.Transferencia;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Entradas, bajas, transferencias y ajuste de costo (BE-60 a BE-63, BE-68). Cada documento ocurre en una sola
 * transacción: documento, líneas, saldos, costo promedio, movimientos y evento de auditoría. La operación es idempotente
 * por {@code operacionId}: un reintento devuelve el documento original sin repetir efectos (sección 6.1).
 */
@Service
public class ServicioMovimientos {

    private final JdbcClient jdbc;
    private final Motor motor;
    private final Operaciones ops;
    private final Emisor emisor;
    private final ServicioConsultas consultas;

    public ServicioMovimientos(JdbcClient jdbc, Motor motor, Operaciones ops, Emisor emisor, ServicioConsultas consultas) {
        this.jdbc = jdbc;
        this.motor = motor;
        this.ops = ops;
        this.emisor = emisor;
        this.consultas = consultas;
    }

    private static UUID operacion(UUID id) {
        if (id == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Falta el identificador de la operación.");
        }
        return id;
    }

    /** Si la operación ya existía, el documento original; si no, el que acaba de crear {@code nuevo}. */
    private Documento original(long n, UUID operacionId, String tipo) {
        var existente = jdbc.sql("SELECT id, tipo FROM documento WHERE negocio_id = :n AND operacion_id = :op").param("n", n).param("op", operacionId)
                .query((rs, i) -> new Object[] {rs.getLong(1), rs.getString(2)}).single();
        if (!tipo.equals(existente[1])) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ese identificador de operación ya se usó en otro tipo de documento.");
        }
        return consultas.documento(n, (Long) existente[0]);
    }

    // ================= Entradas (BE-60) =================

    public record LineaResuelta(Prod producto, Pres presentacion, BigDecimal ingresada, BigDecimal base, BigDecimal costo, String lote,
            java.time.LocalDate caducidad, Long loteId) {
    }

    public Documento entrada(long n, Entrada e) {
        exigir(Permiso.REGISTRAR_ENTRADAS);
        UUID op = operacion(e.operacionId());
        Operaciones.exigirLineas(e.lineas());
        ops.exigirLocal(n, e.localId(), true);
        String proveedor = e.proveedor() == null || e.proveedor().isBlank() ? null : texto(e.proveedor(), "El proveedor", 120);
        List<LineaResuelta> lineas = new ArrayList<>();
        for (LineaEntrada l : e.lineas()) {
            Prod p = ops.producto(n, l.productoId());
            Pres pr = ops.presentacion(n, p.id(), l.presentacionId());
            if (pr != null && !pr.paraCompra()) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "La presentación elegida no sirve para comprar.");
            }
            BigDecimal ingresada = ops.cantidad(l.cantidad());
            BigDecimal costo = null;
            if (l.costo() != null) {
                exigir(Permiso.VER_COSTOS_Y_UTILIDAD);
                costo = importe(l.costo());
                if (costo.signum() < 0) {
                    throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El costo no puede ser negativo.");
                }
            }
            lineas.add(new LineaResuelta(p, pr, ingresada, ops.base(ingresada, pr), costo, l.lote() == null || l.lote().isBlank() ? null : l.lote().trim(),
                    l.caducidad(), null));
        }
        lineas.sort(Comparator.comparingLong(l -> l.producto().id())); // orden de bloqueo
        long usuario = actor();
        return motor.transaccion(() -> {
            var doc = motor.abrirDocumento(n, op, "ENTRADA", e.localId(), null, null, proveedor, null, usuario);
            if (doc.isEmpty()) {
                return original(n, op, "ENTRADA");
            }
            for (LineaResuelta l : lineas) {
                aplicarEntrada(n, doc.get(), e.localId(), l, usuario, null);
            }
            emisor.accion(n, usuario, "ENTRADA_REGISTRADA", Map.of("documentoId", doc.get(), "localId", e.localId(), "lineas", lineas.size()));
            return consultas.documento(n, doc.get());
        });
    }

    /**
     * Aplica una línea de entrada dentro de la transacción de quien llama: lote, saldo, costo promedio y movimiento. Lo usan las
     * entradas y la carga inicial por Excel, para que el costo se calcule siempre igual.
     */
    public long aplicarEntrada(long n, long doc, long localId, LineaResuelta l, long usuario, String motivo) {
        long lineaId = motor.linea(n, doc, l.producto().id(), l.presentacion() == null ? null : l.presentacion().id(), l.ingresada(), l.base(), l.costo());
        long loteId = l.producto().controlaLotes()
                ? motor.lote(n, l.producto().id(), l.lote() != null ? l.lote() : motor.loteAutomatico(), l.caducidad())
                : motor.loteImplicito(n, l.producto().id());
        Costo c = motor.bloquearCosto(n, l.producto().id());
        BigDecimal valor = l.costo() == null ? null : l.ingresada().multiply(l.costo()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal nuevoTotal = c.total().add(l.base());
        Costo nuevo;
        BigDecimal valorMov;
        if (valor != null) {
            valorMov = valor;
            if (c.promedio() == null) {
                // El costo de la entrada pasa a ser el promedio y valora todo el stock.
                BigDecimal prom = valor.divide(l.base(), 2, RoundingMode.HALF_UP);
                nuevo = new Costo(nuevoTotal, prom, nuevoTotal.multiply(prom).setScale(2, RoundingMode.HALF_UP));
            } else {
                BigDecimal acumulado = c.valor().add(valor);
                nuevo = new Costo(nuevoTotal, acumulado.divide(nuevoTotal, 2, RoundingMode.HALF_UP), acumulado);
            }
        } else {
            // Sin costo: el promedio no cambia y las unidades quedan valoradas al promedio vigente, a la espera de completarse.
            valorMov = c.valorDe(l.base());
            nuevo = new Costo(nuevoTotal, c.promedio(), valorMov == null ? c.valor() : c.valor().add(valorMov));
        }
        motor.sumarSaldo(n, localId, l.producto().id(), loteId, l.base());
        motor.movimiento(n, doc, lineaId, l.producto().id(), localId, loteId, "ENTRADA", l.base(), valorMov, valor == null, null, usuario, motivo);
        motor.guardarCosto(n, l.producto().id(), nuevo);
        return loteId;
    }

    // ================= Bajas (BE-62) =================

    public Documento baja(long n, Baja b) {
        exigir(Permiso.DAR_DE_BAJA);
        UUID op = operacion(b.operacionId());
        String motivo = texto(b.motivo(), "El motivo", 250);
        Operaciones.exigirLineas(b.lineas());
        ops.exigirLocal(n, b.localId(), true);
        var lineas = resolverSalidas(n, b.lineas());
        long usuario = actor();
        return motor.transaccion(() -> {
            var doc = motor.abrirDocumento(n, op, "BAJA", b.localId(), null, motivo, null, null, usuario);
            if (doc.isEmpty()) {
                return original(n, op, "BAJA");
            }
            for (Salida l : lineas) {
                long lineaId = motor.linea(n, doc.get(), l.producto().id(), l.presentacion() == null ? null : l.presentacion().id(), l.ingresada(), l.base(), null);
                Costo c = motor.bloquearCosto(n, l.producto().id());
                // La baja puede sacar lotes vencidos: es justamente lo que se da de baja (regla 18).
                for (Toma t : motor.descontar(n, b.localId(), l.producto().id(), l.base(), l.loteId(), true, l.producto().nombre())) {
                    motor.movimiento(n, doc.get(), lineaId, l.producto().id(), b.localId(), t.loteId(), "BAJA", t.cantidad().negate(), c.valorDe(t.cantidad()), false, null,
                            usuario, motivo);
                }
                motor.guardarCosto(n, l.producto().id(), c.sinSalida(l.base()));
            }
            emisor.accion(n, usuario, "BAJA_REGISTRADA", Map.of("documentoId", doc.get(), "localId", b.localId(), "motivo", motivo));
            return consultas.documento(n, doc.get());
        });
    }

    // ================= Transferencias (BE-63) =================

    public Documento transferencia(long n, Transferencia t) {
        exigir(Permiso.TRANSFERIR);
        UUID op = operacion(t.operacionId());
        Operaciones.exigirLineas(t.lineas());
        ops.exigirLocal(n, t.origenId(), true);
        ops.exigirLocal(n, t.destinoId(), false);
        if (t.origenId().equals(t.destinoId())) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El origen y el destino deben ser distintos.");
        }
        var lineas = resolverSalidas(n, t.lineas());
        long usuario = actor();
        return motor.transaccion(() -> {
            var doc = motor.abrirDocumento(n, op, "TRANSFERENCIA", t.origenId(), t.destinoId(), null, null, null, usuario);
            if (doc.isEmpty()) {
                return original(n, op, "TRANSFERENCIA");
            }
            for (Salida l : lineas) {
                long lineaId = motor.linea(n, doc.get(), l.producto().id(), l.presentacion() == null ? null : l.presentacion().id(), l.ingresada(), l.base(), null);
                Costo c = motor.bloquearCosto(n, l.producto().id()); // el costo del negocio no cambia, pero se serializa con los demás movimientos
                // Conserva el lote y la caducidad; un lote vencido no se transfiere (regla 18).
                for (Toma toma : motor.descontar(n, t.origenId(), l.producto().id(), l.base(), l.loteId(), false, l.producto().nombre())) {
                    BigDecimal valor = c.valorDe(toma.cantidad());
                    long salida = motor.movimiento(n, doc.get(), lineaId, l.producto().id(), t.origenId(), toma.loteId(), "TRANSFERENCIA_SALIDA", toma.cantidad().negate(),
                            valor, false, null, usuario, null);
                    motor.sumarSaldo(n, t.destinoId(), l.producto().id(), toma.loteId(), toma.cantidad());
                    motor.movimiento(n, doc.get(), lineaId, l.producto().id(), t.destinoId(), toma.loteId(), "TRANSFERENCIA_ENTRADA", toma.cantidad(), valor, false, salida,
                            usuario, null);
                }
            }
            emisor.accion(n, usuario, "TRANSFERENCIA_REGISTRADA", Map.of("documentoId", doc.get(), "origenId", t.origenId(), "destinoId", t.destinoId()));
            return consultas.documento(n, doc.get());
        });
    }

    private record Salida(Prod producto, Pres presentacion, BigDecimal ingresada, BigDecimal base, Long loteId) {
    }

    private List<Salida> resolverSalidas(long n, List<LineaSalida> entrada) {
        List<Salida> salidas = new ArrayList<>();
        for (LineaSalida l : entrada) {
            Prod p = ops.producto(n, l.productoId());
            Pres pr = ops.presentacion(n, p.id(), l.presentacionId());
            BigDecimal ingresada = ops.cantidad(l.cantidad());
            salidas.add(new Salida(p, pr, ingresada, ops.base(ingresada, pr), l.loteId()));
        }
        salidas.sort(Comparator.comparingLong(s -> s.producto().id())); // orden de bloqueo: producto ascendente
        return salidas;
    }

    // ================= Ajuste de costo (BE-61) =================

    /**
     * Completa el costo de una entrada que quedó sin él. Rige hacia adelante: solo cambia el valor de las unidades de esa entrada
     * que siguen en stock (hasta su cantidad) y nunca las ventas pasadas ni el movimiento original (regla 15, sección 6.3).
     */
    public Documento completarCosto(long n, CompletarCosto c) {
        exigir(Permiso.VER_COSTOS_Y_UTILIDAD);
        UUID op = operacion(c.operacionId());
        if (c.movimientoId() == null || c.costoUnitario() == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Faltan la entrada y el costo.");
        }
        BigDecimal real = importe(c.costoUnitario());
        if (real.signum() < 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El costo no puede ser negativo.");
        }
        long usuario = actor();
        return motor.transaccion(() -> {
            var entrada = jdbc.sql("""
                    SELECT producto_id, local_id, lote_id, cantidad, valor, costo_pendiente FROM movimiento_kardex
                    WHERE negocio_id = :n AND id = :id AND tipo = 'ENTRADA'
                    """).param("n", n).param("id", c.movimientoId())
                    .query((rs, i) -> new Object[] {rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBoolean(6)}).optional()
                    .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "No encontramos esa entrada."));
            long productoId = (Long) entrada[0];
            var doc = motor.abrirDocumento(n, op, "AJUSTE_COSTO", (Long) entrada[1], null, null, null, null, usuario);
            if (doc.isEmpty()) {
                return original(n, op, "AJUSTE_COSTO");
            }
            Costo actual = motor.bloquearCosto(n, productoId);
            if (!(Boolean) entrada[5]) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Esa entrada ya tiene su costo.");
            }
            BigDecimal q = (BigDecimal) entrada[3];
            BigDecimal valorMov = (BigDecimal) entrada[4];
            Costo nuevo;
            BigDecimal diferencia;
            if (valorMov == null) {
                // El producto no tenía costo: el real pasa a ser el promedio y valora todas las unidades en stock.
                BigDecimal acumulado = actual.total().multiply(real).setScale(2, RoundingMode.HALF_UP);
                nuevo = new Costo(actual.total(), real, acumulado);
                diferencia = acumulado.subtract(actual.valor());
            } else {
                BigDecimal provisional = valorMov.divide(q, 6, RoundingMode.HALF_UP);
                BigDecimal u = q.min(actual.total());
                diferencia = u.multiply(real.subtract(provisional)).setScale(2, RoundingMode.HALF_UP);
                BigDecimal acumulado = actual.valor().add(diferencia);
                BigDecimal prom = actual.total().signum() == 0 ? real : acumulado.divide(actual.total(), 2, RoundingMode.HALF_UP);
                nuevo = new Costo(actual.total(), prom, acumulado);
            }
            long ajuste = motor.movimiento(n, doc.get(), null, productoId, (Long) entrada[1], (Long) entrada[2], "AJUSTE_COSTO", BigDecimal.ZERO.setScale(2), diferencia, false, null,
                    usuario, null);
            int nuevaFila = jdbc.sql("INSERT INTO costo_completado (negocio_id, entrada_id, ajuste_id) VALUES (:n, :e, :a) ON CONFLICT DO NOTHING")
                    .param("n", n).param("e", c.movimientoId()).param("a", ajuste).update();
            if (nuevaFila == 0) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Esa entrada ya tiene su costo.");
            }
            motor.guardarCosto(n, productoId, nuevo);
            emisor.accion(n, usuario, "COSTO_COMPLETADO", Map.of("documentoId", doc.get(), "movimientoId", c.movimientoId()));
            return consultas.documento(n, doc.get());
        });
    }
}
