package ec.stockapp.inventarioventas.venta;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.exigir;
import static ec.stockapp.inventarioventas.comun.Contexto.importe;
import static ec.stockapp.inventarioventas.comun.Contexto.opcional;
import static ec.stockapp.inventarioventas.comun.Contexto.texto;

import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.inventario.Motor;
import ec.stockapp.inventarioventas.inventario.Motor.Costo;
import ec.stockapp.inventarioventas.inventario.Motor.Toma;
import ec.stockapp.inventarioventas.inventario.Operaciones;
import ec.stockapp.inventarioventas.inventario.ServicioConsultas;
import ec.stockapp.inventarioventas.venta.VistasVentas.*;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.seguridad.ContextoActual;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Devoluciones de clientes y a proveedores (BE-74, reglas 14 y 26). Lo que el cliente devuelve vuelve al costo congelado de la
 * venta, nunca al promedio de hoy. Si no vuelve al stock queda en el kárdex como entrada y baja con motivo, de modo que la
 * pérdida se ve en las mermas.
 */
@Service
public class ServicioDevoluciones {

    private final JdbcClient jdbc;
    private final Motor motor;
    private final Operaciones ops;
    private final Emisor emisor;
    private final ServicioConsultas consultas;
    private final ServicioVentas ventas;

    public ServicioDevoluciones(JdbcClient jdbc, Motor motor, Operaciones ops, Emisor emisor, ServicioConsultas consultas, ServicioVentas ventas) {
        this.jdbc = jdbc;
        this.motor = motor;
        this.ops = ops;
        this.emisor = emisor;
        this.consultas = consultas;
        this.ventas = ventas;
    }

    private record LineaVendida(long id, long lineaDocumento, long productoId, BigDecimal cantidad, BigDecimal cantidadBase, BigDecimal base, BigDecimal iva, BigDecimal costo,
            BigDecimal ya, BigDecimal yaBase, BigDecimal yaPlata, BigDecimal yaIva) {
    }

    // ================= De clientes =================

    public Devolucion deCliente(long n, DevolucionCliente d) {
        exigir(Permiso.REGISTRAR_DEVOLUCIONES);
        UUID op = operacion(d.operacionId());
        if (d.ventaId() == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Falta la venta.");
        }
        if (d.regresaAlStock() == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Indica si lo devuelto vuelve al stock.");
        }
        boolean regresa = d.regresaAlStock();
        String motivo = regresa ? opcional(d.motivo(), "El motivo", 250) : texto(d.motivo(), "El motivo", 250);
        Operaciones.exigirLineas(d.lineas());
        Set<Long> repetidas = new HashSet<>();
        for (LineaDevuelta l : d.lineas()) {
            if (l.ventaLineaId() == null || !repetidas.add(l.ventaLineaId())) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "Cada línea de la venta se devuelve una sola vez por documento.");
            }
        }
        long venta = d.ventaId();
        var cab = ventaPropia(n, venta);
        long usuario = actor();
        return motor.transaccion(() -> {
            ventas.bloquearVenta(n, venta);
            var doc = motor.abrirDocumento(n, op, "DEVOLUCION_CLIENTE", cab.local(), null, motivo, null, null, usuario);
            if (doc.isEmpty()) {
                return original(n, op, "DEVOLUCION_CLIENTE");
            }
            if (cab.anulada()) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "La venta está anulada: no admite devoluciones.");
            }
            // Las líneas se procesan por producto ascendente para no cruzar bloqueos con otras ventas.
            List<Object[]> pedidas = new ArrayList<>();
            for (LineaDevuelta l : d.lineas()) {
                LineaVendida v = lineaVendida(n, venta, l.ventaLineaId());
                pedidas.add(new Object[] {v, ops.cantidad(l.cantidad())});
            }
            pedidas.sort(Comparator.comparingLong(o -> ((LineaVendida) o[0]).productoId()));
            long devolucion = jdbc.sql("""
                    INSERT INTO devolucion (negocio_id, documento_id, tipo, venta_id, local_id, regresa_stock, motivo, usuario_id)
                    VALUES (:n, :d, 'CLIENTE', :v, :l, :r, :m, :u) RETURNING id
                    """).param("n", n).param("d", doc.get()).param("v", venta).param("l", cab.local()).param("r", regresa).param("m", motivo).param("u", usuario).query(Long.class).single();
            BigDecimal total = BigDecimal.ZERO;
            for (Object[] o : pedidas) {
                LineaVendida v = (LineaVendida) o[0];
                BigDecimal q = (BigDecimal) o[1];
                BigDecimal queda = v.cantidad().subtract(v.ya());
                if (q.compareTo(queda) > 0) {
                    throw new ErrorNegocio(CodigoError.CONFLICTO, "De esa línea solo quedan " + queda.toPlainString() + " por devolver.");
                }
                boolean todo = q.compareTo(queda) == 0;
                // La última devolución de la línea cierra exactamente lo que falta, sin dejar centavos por el redondeo.
                BigDecimal qBase = todo ? v.cantidadBase().subtract(v.yaBase()) : v.cantidadBase().multiply(q).divide(v.cantidad(), 2, RoundingMode.HALF_UP);
                BigDecimal base = todo ? v.base().subtract(v.yaPlata()) : v.base().multiply(q).divide(v.cantidad(), 2, RoundingMode.HALF_UP);
                BigDecimal iva = todo ? v.iva().subtract(v.yaIva()) : v.iva().multiply(q).divide(v.cantidad(), 2, RoundingMode.HALF_UP);
                if (qBase.signum() <= 0) {
                    throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "La cantidad es demasiado pequeña.");
                }
                BigDecimal costo = devolverStock(n, doc.get(), v, qBase, regresa, motivo, cab.local(), usuario);
                jdbc.sql("""
                        INSERT INTO devolucion_linea (negocio_id, devolucion_id, venta_linea_id, producto_id, cantidad, cantidad_base, base, iva, costo)
                        VALUES (:n, :d, :vl, :p, :q, :qb, :base, :iva, :costo)
                        """).param("n", n).param("d", devolucion).param("vl", v.id()).param("p", v.productoId()).param("q", q).param("qb", qBase).param("base", base).param("iva", iva)
                        .param("costo", costo).update();
                total = total.add(base).add(iva);
            }
            emisor.accion(n, usuario, "DEVOLUCION_DE_CLIENTE", Map.of("ventaId", venta, "documentoId", doc.get(), "regresaAlStock", regresa, "total", total));
            return devolucion(n, devolucion);
        });
    }

    /** Regresa al stock (o, si no vuelve, lo da de baja) las unidades devueltas de una línea; devuelve el costo congelado de lo devuelto. */
    private BigDecimal devolverStock(long n, long doc, LineaVendida v, BigDecimal qBase, boolean regresa, String motivo, long local, long usuario) {
        Costo c = motor.bloquearCosto(n, v.productoId());
        var originales = jdbc.sql("""
                SELECT m.id, m.lote_id, -m.cantidad, m.valor,
                       coalesce((SELECT sum(r.cantidad) FROM movimiento_kardex r WHERE r.negocio_id = m.negocio_id AND r.revierte_id = m.id), 0),
                       (SELECT sum(r.valor) FROM movimiento_kardex r WHERE r.negocio_id = m.negocio_id AND r.revierte_id = m.id)
                FROM movimiento_kardex m WHERE m.negocio_id = :n AND m.linea_id = :l AND m.tipo = 'VENTA' ORDER BY m.id
                """).param("n", n).param("l", v.lineaDocumento())
                .query((rs, i) -> new Object[] {rs.getLong(1), rs.getLong(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6)}).list();
        BigDecimal pendiente = qBase;
        BigDecimal costoTotal = null;
        for (Object[] m : originales) {
            if (pendiente.signum() == 0) {
                break;
            }
            BigDecimal queda = ((BigDecimal) m[2]).subtract((BigDecimal) m[4]);
            if (queda.signum() <= 0) {
                continue;
            }
            BigDecimal toma = pendiente.min(queda);
            BigDecimal valorOriginal = (BigDecimal) m[3];
            BigDecimal valor;
            if (valorOriginal == null) {
                valor = c.valorDe(toma); // la venta no tenía costo; si ahora hay promedio, es lo más cercano que existe
            } else if (toma.compareTo(queda) == 0) {
                valor = valorOriginal.subtract(m[5] == null ? BigDecimal.ZERO : (BigDecimal) m[5]);
            } else {
                valor = valorOriginal.multiply(toma).divide((BigDecimal) m[2], 2, RoundingMode.HALF_UP);
            }
            long lote = (Long) m[1];
            long devuelto = motor.movimiento(n, doc, null, v.productoId(), local, lote, "DEVOLUCION_CLIENTE", toma, valor, false, null, (Long) m[0], usuario, motivo);
            if (regresa) {
                motor.sumarSaldo(n, local, v.productoId(), lote, toma);
                c = new Costo(c.total().add(toma), c.promedio(), valor == null ? c.valor() : c.valor().add(valor));
                motor.guardarCosto(n, v.productoId(), c);
            } else {
                // No vuelve al stock: entra y sale en el mismo documento, con el motivo, a su costo congelado (la merma queda en el kárdex).
                motor.movimiento(n, doc, null, v.productoId(), local, lote, "BAJA", toma.negate(), valor, false, devuelto, usuario, motivo);
            }
            if (valor != null) {
                costoTotal = (costoTotal == null ? BigDecimal.ZERO : costoTotal).add(valor);
            }
            pendiente = pendiente.subtract(toma);
        }
        if (pendiente.signum() > 0) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "No se encontraron movimientos suficientes para devolver esa línea.");
        }
        return costoTotal;
    }

    private LineaVendida lineaVendida(long n, long ventaId, long lineaId) {
        return jdbc.sql("""
                SELECT l.id, l.linea_documento_id, l.producto_id, l.cantidad, l.cantidad_base, l.base, l.iva, l.costo,
                       coalesce(sum(dl.cantidad), 0), coalesce(sum(dl.cantidad_base), 0), coalesce(sum(dl.base), 0), coalesce(sum(dl.iva), 0)
                FROM venta_linea l LEFT JOIN devolucion_linea dl ON dl.negocio_id = l.negocio_id AND dl.venta_linea_id = l.id
                WHERE l.negocio_id = :n AND l.venta_id = :v AND l.id = :l GROUP BY l.id, l.negocio_id, l.linea_documento_id, l.producto_id, l.cantidad, l.cantidad_base, l.base, l.iva, l.costo
                """).param("n", n).param("v", ventaId).param("l", lineaId)
                .query((rs, i) -> new LineaVendida(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getBigDecimal(12)))
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "La línea " + lineaId + " no pertenece a esa venta."));
    }

    private record CabVenta(long local, boolean anulada) {
    }

    /** La venta debe ser del negocio y de un local del usuario (quien no es dueño); no se revela si existe. */
    private CabVenta ventaPropia(long n, long id) {
        var c = jdbc.sql("SELECT v.local_id, a.venta_id IS NOT NULL FROM venta v LEFT JOIN venta_anulacion a ON a.negocio_id = v.negocio_id AND a.venta_id = v.id WHERE v.negocio_id = :n AND v.id = :id")
                .param("n", n).param("id", id).query((rs, i) -> new CabVenta(rs.getLong(1), rs.getBoolean(2))).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        var ctx = ContextoActual.requerido();
        if (!ctx.esDueno() && !ctx.puedeOperarEnLocal(c.local())) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        return c;
    }

    // ================= A proveedores =================

    public Devolucion aProveedor(long n, DevolucionProveedor d) {
        exigir(Permiso.REGISTRAR_DEVOLUCIONES);
        UUID op = operacion(d.operacionId());
        String proveedor = opcional(d.proveedor(), "El proveedor", 120);
        String motivo = opcional(d.motivo(), "El motivo", 250);
        Operaciones.exigirLineas(d.lineas());
        ops.exigirLocal(n, d.localId(), true);
        record Salida(Operaciones.Prod p, Operaciones.Pres pr, BigDecimal ingresada, BigDecimal base, Long lote) {
        }
        List<Salida> salidas = new ArrayList<>();
        for (LineaProveedor l : d.lineas()) {
            var p = ops.producto(n, l.productoId());
            var pr = ops.presentacion(n, p.id(), l.presentacionId());
            BigDecimal ingresada = ops.cantidad(l.cantidad());
            salidas.add(new Salida(p, pr, ingresada, ops.base(ingresada, pr), l.loteId()));
        }
        salidas.sort(Comparator.comparingLong(s -> s.p().id()));
        long usuario = actor();
        long local = d.localId();
        return motor.transaccion(() -> {
            var doc = motor.abrirDocumento(n, op, "DEVOLUCION_PROVEEDOR", local, null, motivo, proveedor, null, usuario);
            if (doc.isEmpty()) {
                return original(n, op, "DEVOLUCION_PROVEEDOR");
            }
            long devolucion = jdbc.sql("""
                    INSERT INTO devolucion (negocio_id, documento_id, tipo, local_id, motivo, proveedor, usuario_id) VALUES (:n, :d, 'PROVEEDOR', :l, :m, :p, :u) RETURNING id
                    """).param("n", n).param("d", doc.get()).param("l", local).param("m", motivo).param("p", proveedor).param("u", usuario).query(Long.class).single();
            for (Salida s : salidas) {
                long lineaDoc = motor.linea(n, doc.get(), s.p().id(), s.pr() == null ? null : s.pr().id(), s.ingresada(), s.base(), null);
                Costo c = motor.bloquearCosto(n, s.p().id());
                BigDecimal costo = null;
                // Se puede devolver al proveedor incluso un lote vencido (es una de las razones para hacerlo).
                for (Toma t : motor.descontar(n, local, s.p().id(), s.base(), s.lote(), true, s.p().nombre())) {
                    BigDecimal valor = c.valorDe(t.cantidad());
                    motor.movimiento(n, doc.get(), lineaDoc, s.p().id(), local, t.loteId(), "DEVOLUCION_PROVEEDOR", t.cantidad().negate(), valor, false, null, usuario, motivo);
                    if (valor != null) {
                        costo = costo == null ? valor : costo.add(valor);
                    }
                }
                motor.guardarCosto(n, s.p().id(), c.sinSalida(s.base()));
            }
            emisor.accion(n, usuario, "DEVOLUCION_A_PROVEEDOR", Map.of("documentoId", doc.get(), "localId", local, "lineas", salidas.size()));
            return devolucion(n, devolucion);
        });
    }

    // ================= Lectura =================

    private Devolucion original(long n, UUID op, String tipo) {
        var d = jdbc.sql("SELECT id, tipo FROM documento WHERE negocio_id = :n AND operacion_id = :op").param("n", n).param("op", op)
                .query((rs, i) -> new Object[] {rs.getLong(1), rs.getString(2)}).single();
        if (!tipo.equals(d[1])) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ese identificador de operación ya se usó en otro documento.");
        }
        return devolucion(n, jdbc.sql("SELECT id FROM devolucion WHERE negocio_id = :n AND documento_id = :d").param("n", n).param("d", d[0]).query(Long.class).single());
    }

    public Devolucion devolucion(long n, long id) {
        var h = jdbc.sql("SELECT documento_id, tipo, venta_id, local_id, regresa_stock, motivo, proveedor, fecha FROM devolucion WHERE negocio_id = :n AND id = :id")
                .param("n", n).param("id", id).query((rs, i) -> new Object[] {rs.getLong(1), rs.getString(2), rs.getObject(3), rs.getLong(4), rs.getObject(5), rs.getString(6),
                        rs.getString(7), rs.getTimestamp(8).toInstant()}).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        List<LineaDevolucion> lineas = jdbc.sql("SELECT venta_linea_id, producto_id, cantidad, base, iva FROM devolucion_linea WHERE negocio_id = :n AND devolucion_id = :d ORDER BY id")
                .param("n", n).param("d", id).query((rs, i) -> {
                    BigDecimal base = rs.getBigDecimal(4);
                    BigDecimal iva = rs.getBigDecimal(5);
                    return new LineaDevolucion((Long) rs.getObject(1), rs.getLong(2), rs.getBigDecimal(3), base, iva, base == null ? null : base.add(iva));
                }).list();
        BigDecimal total = lineas.stream().filter(l -> l.total() != null).map(LineaDevolucion::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Devolucion(id, (String) h[1], (Long) h[2], (Long) h[3], (Boolean) h[4], (String) h[5], (String) h[6], (java.time.Instant) h[7], "CLIENTE".equals(h[1]) ? total : null, lineas,
                consultas.documento(n, (Long) h[0]));
    }

    private static UUID operacion(UUID id) {
        if (id == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Falta el identificador de la operación.");
        }
        return id;
    }
}
