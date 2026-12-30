package ec.stockapp.inventarioventas.venta;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.exigir;
import static ec.stockapp.inventarioventas.comun.Contexto.importe;
import static ec.stockapp.inventarioventas.comun.Contexto.texto;
import static ec.stockapp.inventarioventas.comun.Contexto.tiene;

import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.inventario.Motor;
import ec.stockapp.inventarioventas.inventario.Motor.Costo;
import ec.stockapp.inventarioventas.inventario.Motor.Toma;
import ec.stockapp.inventarioventas.inventario.Operaciones;
import ec.stockapp.inventarioventas.inventario.Operaciones.Pres;
import ec.stockapp.inventarioventas.inventario.Operaciones.Prod;
import ec.stockapp.inventarioventas.venta.VistasVentas.*;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.seguridad.ContextoActual;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ventas (BE-70..73), anulaciones (BE-75), consulta (BE-76) y panel (BE-77). Una venta es una sola transacción: descuenta el
 * stock con el mismo motor del kárdex, congela precio, IVA y costo en cada línea y toma el número consecutivo al final.
 */
@Service
public class ServicioVentas {

    private final JdbcClient jdbc;
    private final Motor motor;
    private final Operaciones ops;
    private final Emisor emisor;

    public ServicioVentas(JdbcClient jdbc, Motor motor, Operaciones ops, Emisor emisor) {
        this.jdbc = jdbc;
        this.motor = motor;
        this.ops = ops;
        this.emisor = emisor;
    }

    private record Preparada(Prod producto, Pres presentacion, BigDecimal cantidad, BigDecimal base, Long loteId, String nombrePresentacion, BigDecimal precio,
            long tarifaId, BigDecimal porcentaje, CalculoVenta.Linea calculo, String tipoDescuento, BigDecimal valorDescuento) {
    }

    private record Resuelta(Preparada p, long lineaDocumento, BigDecimal costo) {
    }

    // ================= Registrar (BE-70) =================

    public Venta registrar(long n, NuevaVenta v) {
        exigir(Permiso.REGISTRAR_VENTAS);
        UUID op = operacion(v.operacionId());
        Operaciones.exigirLineas(v.lineas());
        ops.exigirLocal(n, v.localId(), true);
        String formaPago = formaPago(v.formaPagoId());
        if (v.clienteId() != null) {
            Boolean activo = jdbc.sql("SELECT activo FROM cliente WHERE negocio_id = :n AND id = :id").param("n", n).param("id", v.clienteId()).query(Boolean.class).optional()
                    .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "El cliente no existe."));
            if (!activo) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "El cliente está desactivado.");
            }
        }
        List<Preparada> lineas = preparar(n, v.lineas());
        long usuario = actor();
        boolean confirmado = Boolean.TRUE.equals(v.confirmaPrecioBajoCosto());
        long local = v.localId();
        return motor.transaccion(() -> {
            var doc = motor.abrirDocumento(n, op, "VENTA", local, null, null, null, null, usuario);
            if (doc.isEmpty()) {
                return original(n, op);
            }
            List<Resuelta> resueltas = new ArrayList<>();
            List<String> bajoCosto = new ArrayList<>();
            for (Preparada l : lineas) {
                long lineaDoc = motor.linea(n, doc.get(), l.producto().id(), l.presentacion() == null ? null : l.presentacion().id(), l.cantidad(), l.base(), null);
                Costo c = motor.bloquearCosto(n, l.producto().id());
                BigDecimal precioBase = l.calculo().base().divide(l.base(), 6, RoundingMode.HALF_UP);
                if (c.promedio() != null && precioBase.compareTo(c.promedio()) < 0) {
                    bajoCosto.add(l.producto().nombre());
                }
                BigDecimal costo = null;
                boolean conCosto = true;
                for (Toma t : motor.descontar(n, local, l.producto().id(), l.base(), l.loteId(), false, l.producto().nombre())) {
                    BigDecimal valor = c.valorDe(t.cantidad());
                    motor.movimiento(n, doc.get(), lineaDoc, l.producto().id(), local, t.loteId(), "VENTA", t.cantidad().negate(), valor, false, null, usuario, null);
                    if (valor == null) {
                        conCosto = false;
                    } else {
                        costo = costo == null ? valor : costo.add(valor);
                    }
                }
                motor.guardarCosto(n, l.producto().id(), c.sinSalida(l.base()));
                resueltas.add(new Resuelta(l, lineaDoc, conCosto ? costo : null));
            }
            if (!bajoCosto.isEmpty() && !confirmado) {
                // Se avisa sin bloquear: el cliente repite la venta confirmando, y la transacción completa se deshace mientras tanto.
                throw new ErrorNegocio(CodigoError.PRECIO_BAJO_COSTO, "Se vende por debajo del costo: " + String.join(", ", new LinkedHashSet<>(bajoCosto)) + ". Confirma para continuar.");
            }
            BigDecimal subtotal = suma(resueltas, r -> r.p().calculo().base());
            BigDecimal descuento = suma(resueltas, r -> r.p().calculo().descuento());
            BigDecimal iva = suma(resueltas, r -> r.p().calculo().iva());
            long numero = jdbc.sql("""
                    INSERT INTO contador_negocio (negocio_id, ultima_venta) VALUES (:n, 1)
                    ON CONFLICT (negocio_id) DO UPDATE SET ultima_venta = contador_negocio.ultima_venta + 1 RETURNING ultima_venta
                    """).param("n", n).query(Long.class).single();
            long ventaId = jdbc.sql("""
                    INSERT INTO venta (negocio_id, documento_id, numero, local_id, cliente_id, forma_pago_id, vendedor_id, subtotal, descuento, iva, total)
                    VALUES (:n, :doc, :num, :local, :cliente, :fp, :vend, :sub, :desc, :iva, :total) RETURNING id
                    """).param("n", n).param("doc", doc.get()).param("num", numero).param("local", local).param("cliente", v.clienteId()).param("fp", v.formaPagoId())
                    .param("vend", usuario).param("sub", subtotal).param("desc", descuento).param("iva", iva).param("total", subtotal.add(iva)).query(Long.class).single();
            for (Resuelta r : resueltas) {
                Preparada l = r.p();
                var c = l.calculo();
                jdbc.sql("""
                        INSERT INTO venta_linea (negocio_id, venta_id, linea_documento_id, producto_id, presentacion_id, cantidad, cantidad_base, precio_sin_iva, descuento_tipo,
                                                 descuento_valor, descuento, base, tarifa_iva_id, tarifa_porcentaje, iva, total, costo)
                        VALUES (:n, :v, :ld, :p, :pr, :q, :qb, :precio, :dt, :dv, :desc, :base, :tarifa, :pct, :iva, :total, :costo)
                        """).param("n", n).param("v", ventaId).param("ld", r.lineaDocumento()).param("p", l.producto().id()).param("pr", l.presentacion() == null ? null : l.presentacion().id())
                        .param("q", l.cantidad()).param("qb", l.base()).param("precio", l.precio()).param("dt", l.tipoDescuento()).param("dv", l.valorDescuento())
                        .param("desc", c.descuento()).param("base", c.base()).param("tarifa", l.tarifaId()).param("pct", l.porcentaje()).param("iva", c.iva()).param("total", c.total())
                        .param("costo", r.costo()).update();
            }
            java.util.Map<String, Object> datos = new java.util.LinkedHashMap<>();
            datos.put("ventaId", ventaId);
            datos.put("numero", numero);
            datos.put("localId", local);
            datos.put("clienteId", v.clienteId());
            datos.put("formaPagoId", v.formaPagoId());
            datos.put("vendedorId", usuario);
            datos.put("subtotal", subtotal);
            datos.put("descuento", descuento);
            datos.put("iva", iva);
            datos.put("total", subtotal.add(iva));
            datos.put("lineas", resueltas.stream().map(r -> Map.of("productoId", r.p().producto().id(), "cantidadBase", r.p().base(), "precioSinIva", r.p().precio(),
                    "tarifaPorcentaje", r.p().porcentaje(), "total", r.p().calculo().total())).toList());
            emisor.negocio(ec.stockapp.contratos.eventos.TiposEvento.VENTA_REGISTRADA, n, datos);
            return detalle(n, ventaId);
        });
    }

    private static BigDecimal suma(List<Resuelta> l, java.util.function.Function<Resuelta, BigDecimal> f) {
        BigDecimal s = BigDecimal.ZERO.setScale(2);
        for (Resuelta r : l) {
            s = s.add(f.apply(r));
        }
        return s;
    }

    private String formaPago(Long id) {
        if (id == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Elige la forma de pago.");
        }
        var fila = jdbc.sql("SELECT nombre, activa FROM forma_pago_ref WHERE id = :id").param("id", id).query((rs, i) -> new Object[] {rs.getString(1), rs.getBoolean(2)}).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.VALIDACION, "La forma de pago no existe."));
        if (!(Boolean) fila[1]) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La forma de pago está desactivada.");
        }
        return (String) fila[0];
    }

    private List<Preparada> preparar(long n, List<LineaVenta> entrada) {
        List<Preparada> lista = new ArrayList<>();
        for (LineaVenta l : entrada) {
            Prod p = ops.producto(n, l.productoId());
            Pres pr = ops.presentacion(n, p.id(), l.presentacionId());
            if (pr != null && !pr.paraVenta()) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "Esa presentación no se vende.");
            }
            BigDecimal cantidad = ops.cantidad(l.cantidad());
            BigDecimal base = ops.base(cantidad, pr);
            var fila = jdbc.sql("""
                    SELECT p.precio_sin_iva, t.id, t.porcentaje, pr.nombre, pr.precio_sin_iva
                    FROM producto p JOIN tarifa_iva_ref t ON t.id = p.tarifa_iva_id LEFT JOIN presentacion pr ON pr.negocio_id = p.negocio_id AND pr.id = :pres
                    WHERE p.negocio_id = :n AND p.id = :p AND t.activa AND t.rige_desde <= :hoy
                    """).param("n", n).param("p", p.id()).param("pres", pr == null ? null : pr.id()).param("hoy", java.sql.Date.valueOf(motor.hoy()))
                    .query((rs, i) -> new Object[] {rs.getBigDecimal(1), rs.getLong(2), rs.getBigDecimal(3), rs.getString(4), rs.getBigDecimal(5)}).optional()
                    .orElseThrow(() -> new ErrorNegocio(CodigoError.VALIDACION, "«" + p.nombre() + "» no tiene una tarifa de IVA vigente."));
            BigDecimal precio = (BigDecimal) fila[0];
            if (pr != null) {
                precio = fila[4] != null ? (BigDecimal) fila[4] : precio.multiply(pr.equivalencia()).setScale(2, RoundingMode.HALF_UP);
            }
            BigDecimal valorDescuento = l.descuento() == null ? null : importe(l.descuento());
            String tipo = l.descuentoTipo() == null || l.descuentoTipo().isBlank() ? null : l.descuentoTipo();
            if (tipo == null && valorDescuento != null && valorDescuento.signum() != 0) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "Indica si el descuento es PORCENTAJE o MONTO.");
            }
            var calculo = CalculoVenta.calcular(precio, cantidad, tipo, valorDescuento, (BigDecimal) fila[2]);
            lista.add(new Preparada(p, pr, cantidad, base, l.loteId(), (String) fila[3], precio, (Long) fila[1], (BigDecimal) fila[2], calculo, tipo, tipo == null ? null : valorDescuento));
        }
        lista.sort(Comparator.comparingLong(x -> x.producto().id())); // orden de bloqueo: producto ascendente
        return lista;
    }

    private static UUID operacion(UUID id) {
        if (id == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Falta el identificador de la operación.");
        }
        return id;
    }

    /** Reintento: devuelve la venta original; un identificador usado por otro tipo de documento es un conflicto. */
    private Venta original(long n, UUID op) {
        var d = jdbc.sql("SELECT id, tipo FROM documento WHERE negocio_id = :n AND operacion_id = :op").param("n", n).param("op", op)
                .query((rs, i) -> new Object[] {rs.getLong(1), rs.getString(2)}).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.CONFLICTO));
        if (!"VENTA".equals(d[1])) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ese identificador de operación ya se usó en otro documento.");
        }
        long ventaId = jdbc.sql("SELECT id FROM venta WHERE negocio_id = :n AND documento_id = :d").param("n", n).param("d", d[0]).query(Long.class).single();
        return detalle(n, ventaId);
    }

    // ================= Consulta (BE-76) =================

    private record Cabecera(long id, long numero, UUID operacion, long localId, Long clienteId, String cliente, long formaPagoId, String formaPago, long vendedor, BigDecimal subtotal,
            BigDecimal descuento, BigDecimal iva, BigDecimal total, java.time.Instant fecha, java.time.Instant anuladaEn, String motivoAnulacion, long documentoId) {
    }

    private Cabecera cabecera(long n, long id) {
        Cabecera c = jdbc.sql("""
                SELECT v.id, v.numero, d.operacion_id, v.local_id, v.cliente_id, c.nombre, v.forma_pago_id, fp.nombre, v.vendedor_id, v.subtotal, v.descuento, v.iva, v.total, v.fecha,
                       a.fecha, a.motivo, v.documento_id
                FROM venta v JOIN documento d ON d.negocio_id = v.negocio_id AND d.id = v.documento_id
                LEFT JOIN cliente c ON c.negocio_id = v.negocio_id AND c.id = v.cliente_id
                LEFT JOIN forma_pago_ref fp ON fp.id = v.forma_pago_id
                LEFT JOIN venta_anulacion a ON a.negocio_id = v.negocio_id AND a.venta_id = v.id
                WHERE v.negocio_id = :n AND v.id = :id
                """).param("n", n).param("id", id).query((rs, i) -> new Cabecera(rs.getLong(1), rs.getLong(2), rs.getObject(3, UUID.class), rs.getLong(4), (Long) rs.getObject(5),
                        rs.getString(6), rs.getLong(7), rs.getString(8), rs.getLong(9), rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getBigDecimal(12), rs.getBigDecimal(13),
                        rs.getTimestamp(14).toInstant(), rs.getTimestamp(15) == null ? null : rs.getTimestamp(15).toInstant(), rs.getString(16), rs.getLong(17)))
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        // Quien no ve todas las ventas solo ve las suyas; quien no es dueño, solo las de sus locales. No se revela que existe.
        var ctx = ContextoActual.requerido();
        if ((!tiene(Permiso.VER_TODAS_LAS_VENTAS) && c.vendedor() != ctx.cuentaId()) || (!ctx.esDueno() && !ctx.puedeOperarEnLocal(c.localId()))) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        return c;
    }

    @Transactional(readOnly = true)
    public Venta ver(long n, long id) {
        exigirConsulta();
        return detalle(n, id);
    }

    private Venta detalle(long n, long id) {
        Cabecera c = cabecera(n, id);
        boolean costos = tiene(Permiso.VER_COSTOS_Y_UTILIDAD);
        List<LineaDeVenta> lineas = jdbc.sql("""
                SELECT l.id, l.producto_id, p.nombre, l.presentacion_id, pr.nombre, l.cantidad, l.cantidad_base, l.precio_sin_iva, l.descuento_tipo, l.descuento_valor, l.descuento,
                       l.base, l.tarifa_porcentaje, l.iva, l.total, l.costo,
                       coalesce((SELECT sum(dl.cantidad) FROM devolucion_linea dl WHERE dl.negocio_id = l.negocio_id AND dl.venta_linea_id = l.id), 0)
                FROM venta_linea l JOIN producto p ON p.negocio_id = l.negocio_id AND p.id = l.producto_id
                LEFT JOIN presentacion pr ON pr.negocio_id = l.negocio_id AND pr.id = l.presentacion_id
                WHERE l.negocio_id = :n AND l.venta_id = :v ORDER BY l.id
                """).param("n", n).param("v", id).query((rs, i) -> {
                    BigDecimal costo = rs.getBigDecimal(16);
                    BigDecimal base = rs.getBigDecimal(12);
                    return new LineaDeVenta(rs.getLong(1), rs.getLong(2), rs.getString(3), (Long) rs.getObject(4), rs.getString(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                            rs.getBigDecimal(8), rs.getString(9), rs.getBigDecimal(10), rs.getBigDecimal(11), base, rs.getBigDecimal(13), rs.getBigDecimal(14), rs.getBigDecimal(15),
                            costos ? costo : null, costos && costo != null ? base.subtract(costo) : null, rs.getBigDecimal(17));
                }).list();
        BigDecimal costoTotal = null;
        BigDecimal utilidad = null;
        if (costos) {
            for (LineaDeVenta l : lineas) {
                if (l.costo() != null) { // sin costo la utilidad es "no disponible" y no se suma (regla 15)
                    costoTotal = (costoTotal == null ? BigDecimal.ZERO : costoTotal).add(l.costo());
                    utilidad = (utilidad == null ? BigDecimal.ZERO : utilidad).add(l.utilidad());
                }
            }
        }
        BigDecimal devuelto = jdbc.sql("SELECT coalesce(sum(dl.base + dl.iva), 0) FROM devolucion d JOIN devolucion_linea dl ON dl.negocio_id = d.negocio_id AND dl.devolucion_id = d.id WHERE d.negocio_id = :n AND d.venta_id = :v")
                .param("n", n).param("v", id).query(BigDecimal.class).single();
        return new Venta(c.id(), c.numero(), c.operacion(), c.localId(), c.clienteId(), c.cliente(), c.formaPagoId(), c.formaPago(), c.vendedor(), c.subtotal(), c.descuento(), c.iva(), c.total(),
                costoTotal, utilidad, c.fecha(), c.anuladaEn() != null, c.anuladaEn(), c.motivoAnulacion(), devuelto, VistasVentas.AVISO, lineas);
    }

    private static void exigirConsulta() {
        if (!tiene(Permiso.REGISTRAR_VENTAS) && !tiene(Permiso.VER_TODAS_LAS_VENTAS)) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO);
        }
    }

    @Transactional(readOnly = true)
    public PaginaVentas listar(long n, Long localId, LocalDate desde, LocalDate hasta, Long vendedorId, Long productoId, Long clienteId, Long numero, Boolean anuladas, Long cursor, int limite) {
        exigirConsulta();
        int lim = Math.max(1, Math.min(limite, 200));
        var ctx = ContextoActual.requerido();
        StringBuilder sql = new StringBuilder("""
                SELECT v.id, v.numero, v.fecha, v.local_id, c.nombre, fp.nombre, v.vendedor_id, v.total, a.venta_id IS NOT NULL,
                       coalesce((SELECT sum(dl.base + dl.iva) FROM devolucion d JOIN devolucion_linea dl ON dl.negocio_id = d.negocio_id AND dl.devolucion_id = d.id
                                 WHERE d.negocio_id = v.negocio_id AND d.venta_id = v.id), 0)
                FROM venta v LEFT JOIN cliente c ON c.negocio_id = v.negocio_id AND c.id = v.cliente_id
                LEFT JOIN forma_pago_ref fp ON fp.id = v.forma_pago_id
                LEFT JOIN venta_anulacion a ON a.negocio_id = v.negocio_id AND a.venta_id = v.id
                WHERE v.negocio_id = :n
                """);
        Map<String, Object> p = new HashMap<>();
        p.put("n", n);
        if (!tiene(Permiso.VER_TODAS_LAS_VENTAS)) {
            sql.append(" AND v.vendedor_id = :yo");
            p.put("yo", ctx.cuentaId());
        } else if (vendedorId != null) {
            sql.append(" AND v.vendedor_id = :vend");
            p.put("vend", vendedorId);
        }
        if (!ctx.esDueno()) {
            sql.append(" AND v.local_id = ANY(:visibles)");
            p.put("visibles", ctx.locales().toArray(new Long[0]));
        }
        if (localId != null) {
            sql.append(" AND v.local_id = :local");
            p.put("local", localId);
        }
        sql.append(rango(desde, hasta, p, "v.fecha"));
        if (clienteId != null) {
            sql.append(" AND v.cliente_id = :cli");
            p.put("cli", clienteId);
        }
        if (numero != null) {
            sql.append(" AND v.numero = :num");
            p.put("num", numero);
        }
        if (productoId != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM venta_linea l WHERE l.negocio_id = v.negocio_id AND l.venta_id = v.id AND l.producto_id = :prod)");
            p.put("prod", productoId);
        }
        if (anuladas != null) {
            sql.append(anuladas ? " AND a.venta_id IS NOT NULL" : " AND a.venta_id IS NULL");
        }
        if (cursor != null) {
            sql.append(" AND v.id < :cursor");
            p.put("cursor", cursor);
        }
        sql.append(" ORDER BY v.id DESC LIMIT :lim");
        p.put("lim", lim + 1);
        var q = jdbc.sql(sql.toString());
        for (var e : p.entrySet()) {
            q = q.param(e.getKey(), e.getValue());
        }
        List<ResumenVenta> filas = new ArrayList<>(q.query((rs, i) -> new ResumenVenta(rs.getLong(1), rs.getLong(2), rs.getTimestamp(3).toInstant(), rs.getLong(4), rs.getString(5), rs.getString(6),
                rs.getLong(7), rs.getBigDecimal(8), rs.getBoolean(9), rs.getBigDecimal(10))).list());
        Long siguiente = null;
        if (filas.size() > lim) {
            filas.remove(filas.size() - 1);
            siguiente = filas.get(filas.size() - 1).id();
        }
        return new PaginaVentas(filas, siguiente);
    }

    /** Condición por día calendario de Ecuador: {@code hasta} incluye todo ese día. */
    private static String rango(LocalDate desde, LocalDate hasta, Map<String, Object> p, String columna) {
        StringBuilder s = new StringBuilder();
        if (desde != null) {
            s.append(" AND ").append(columna).append(" >= :desde");
            p.put("desde", Timestamp.from(desde.atStartOfDay(Motor.ECUADOR).toInstant()));
        }
        if (hasta != null) {
            s.append(" AND ").append(columna).append(" < :hasta");
            p.put("hasta", Timestamp.from(hasta.plusDays(1).atStartOfDay(Motor.ECUADOR).toInstant()));
        }
        return s.toString();
    }

    // ================= Anulación (BE-75) =================

    /** Una venta con devoluciones no se anula: las unidades ya devueltas volverían dos veces al stock. */
    public Venta anular(long n, long ventaId, AnularVenta a) {
        exigir(Permiso.ANULAR_VENTAS);
        UUID op = operacion(a.operacionId());
        String motivo = texto(a.motivo(), "El motivo", 250);
        Cabecera previa = cabecera(n, ventaId);
        long usuario = actor();
        return motor.transaccion(() -> {
            bloquearVenta(n, ventaId);
            var doc = motor.abrirDocumento(n, op, "ANULACION_VENTA", previa.localId(), null, motivo, null, null, usuario);
            if (doc.isEmpty()) {
                var d = jdbc.sql("SELECT d.tipo, a.venta_id FROM documento d LEFT JOIN venta_anulacion a ON a.negocio_id = d.negocio_id AND a.documento_id = d.id WHERE d.negocio_id = :n AND d.operacion_id = :op")
                        .param("n", n).param("op", op).query((rs, i) -> new Object[] {rs.getString(1), rs.getObject(2)}).single();
                if (!"ANULACION_VENTA".equals(d[0]) || !Long.valueOf(ventaId).equals(d[1])) {
                    throw new ErrorNegocio(CodigoError.CONFLICTO, "Ese identificador de operación ya se usó en otro documento.");
                }
                return detalle(n, ventaId);
            }
            if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM venta_anulacion WHERE negocio_id = :n AND venta_id = :v)").param("n", n).param("v", ventaId).query(Boolean.class).single()) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Esta venta ya está anulada.");
            }
            if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM devolucion WHERE negocio_id = :n AND venta_id = :v)").param("n", n).param("v", ventaId).query(Boolean.class).single()) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Esta venta tiene devoluciones: no se puede anular.");
            }
            var originales = jdbc.sql("""
                    SELECT id, producto_id, local_id, lote_id, cantidad, valor FROM movimiento_kardex
                    WHERE negocio_id = :n AND documento_id = :d AND tipo = 'VENTA' ORDER BY producto_id, id
                    """).param("n", n).param("d", previa.documentoId())
                    .query((rs, i) -> new Object[] {rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getBigDecimal(5), rs.getBigDecimal(6)}).list();
            for (Object[] m : originales) {
                long producto = (Long) m[1];
                BigDecimal q = ((BigDecimal) m[4]).negate();
                Costo c = motor.bloquearCosto(n, producto);
                // Vuelve al costo congelado de la venta (regla 26); el promedio vigente no cambia.
                BigDecimal valor = m[5] != null ? (BigDecimal) m[5] : c.valorDe(q);
                motor.sumarSaldo(n, (Long) m[2], producto, (Long) m[3], q);
                motor.movimiento(n, doc.get(), null, producto, (Long) m[2], (Long) m[3], "ANULACION_VENTA", q, valor, false, null, (Long) m[0], usuario, motivo);
                motor.guardarCosto(n, producto, new Costo(c.total().add(q), c.promedio(), valor == null ? c.valor() : c.valor().add(valor)));
            }
            jdbc.sql("INSERT INTO venta_anulacion (negocio_id, venta_id, documento_id, motivo, usuario_id) VALUES (:n, :v, :d, :m, :u)").param("n", n).param("v", ventaId)
                    .param("d", doc.get()).param("m", motivo).param("u", usuario).update();
            emisor.accion(n, usuario, "VENTA_ANULADA", Map.of("ventaId", ventaId, "numero", previa.numero(), "total", previa.total(), "motivo", motivo));
            emisor.negocio(ec.stockapp.contratos.eventos.TiposEvento.VENTA_ANULADA, n, Map.of("ventaId", ventaId, "numero", previa.numero(), "localId", previa.localId(), "total", previa.total()));
            return detalle(n, ventaId);
        });
    }

    /** Serializa devoluciones y anulaciones de una misma venta sin necesitar UPDATE sobre tablas de solo inserción. */
    void bloquearVenta(long n, long ventaId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:clave, 0))").param("clave", "venta:" + n + ":" + ventaId).query().singleRow();
    }

    // ================= Panel (BE-77) =================

    @Transactional(readOnly = true)
    public Panel panel(long n, Long localId, LocalDate desde, LocalDate hasta) {
        exigirConsulta();
        var ctx = ContextoActual.requerido();
        boolean todas = tiene(Permiso.VER_TODAS_LAS_VENTAS);
        boolean costos = tiene(Permiso.VER_COSTOS_Y_UTILIDAD);
        LocalDate hoy = motor.hoy();
        // Quien solo ve lo suyo ve únicamente el día de hoy.
        LocalDate d = todas && desde != null ? desde : todas ? hoy : hoy;
        LocalDate h = todas && hasta != null ? hasta : todas ? d : hoy;
        if (!todas) {
            d = hoy;
            h = hoy;
        }
        Set<Long> visibles = ops.localesVisibles();
        if (localId != null && visibles != null && !visibles.contains(localId)) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO, "No tienes asignado ese local.");
        }
        Map<String, Object> p = new HashMap<>();
        p.put("n", n);
        String filtroVenta = rango(d, h, p, "v.fecha");
        if (!todas) {
            filtroVenta += " AND v.vendedor_id = :yo";
            p.put("yo", ctx.cuentaId());
        }
        if (localId != null) {
            filtroVenta += " AND v.local_id = :local";
            p.put("local", localId);
        } else if (visibles != null) {
            filtroVenta += " AND v.local_id = ANY(:visibles)";
            p.put("visibles", visibles.toArray(new Long[0]));
        }
        var resumen = ejecutar("""
                SELECT count(*) FILTER (WHERE a.venta_id IS NULL), coalesce(sum(v.total) FILTER (WHERE a.venta_id IS NULL), 0),
                       coalesce(sum(v.subtotal) FILTER (WHERE a.venta_id IS NULL), 0), coalesce(sum(v.iva) FILTER (WHERE a.venta_id IS NULL), 0),
                       count(*) FILTER (WHERE a.venta_id IS NOT NULL), coalesce(sum(v.total) FILTER (WHERE a.venta_id IS NOT NULL), 0)
                FROM venta v LEFT JOIN venta_anulacion a ON a.negocio_id = v.negocio_id AND a.venta_id = v.id
                WHERE v.negocio_id = :n""" + filtroVenta, p).query((rs, i) -> new Object[] {rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getLong(5),
                        rs.getBigDecimal(6)}).single();

        // Devoluciones del período (por su propia fecha) de ventas que el usuario puede ver.
        Map<String, Object> pd = new HashMap<>(p);
        String filtroDev = rango(d, h, pd, "dev.fecha").replace(":desde", ":desde").replace(":hasta", ":hasta");
        String filtroV2 = filtroVenta.replaceAll(" AND v\\.fecha [<>]=? :(desde|hasta)", "");
        var devo = ejecutar("""
                SELECT coalesce(sum(dl.base + dl.iva), 0),
                       coalesce(sum(dl.base - CASE WHEN dev.regresa_stock THEN dl.costo ELSE 0 END) FILTER (WHERE vl.costo IS NOT NULL), 0)
                FROM devolucion dev JOIN devolucion_linea dl ON dl.negocio_id = dev.negocio_id AND dl.devolucion_id = dev.id
                JOIN venta v ON v.negocio_id = dev.negocio_id AND v.id = dev.venta_id
                JOIN venta_linea vl ON vl.negocio_id = dl.negocio_id AND vl.id = dl.venta_linea_id
                WHERE dev.negocio_id = :n AND dev.tipo = 'CLIENTE'""" + filtroDev + filtroV2, pd).query((rs, i) -> new Object[] {rs.getBigDecimal(1), rs.getBigDecimal(2)}).single();

        BigDecimal utilidad = null;
        BigDecimal valorInventario = null;
        if (costos) {
            BigDecimal ventas = ejecutar("""
                    SELECT coalesce(sum(l.base - l.costo) FILTER (WHERE l.costo IS NOT NULL), 0) FROM venta v JOIN venta_linea l ON l.negocio_id = v.negocio_id AND l.venta_id = v.id
                    LEFT JOIN venta_anulacion a ON a.negocio_id = v.negocio_id AND a.venta_id = v.id WHERE v.negocio_id = :n AND a.venta_id IS NULL""" + filtroVenta, p)
                    .query(BigDecimal.class).single();
            utilidad = ventas.subtract((BigDecimal) devo[1]);
            Map<String, Object> pi = new HashMap<>();
            pi.put("n", n);
            String fl = "";
            if (localId != null) {
                fl = " AND s.local_id = :local";
                pi.put("local", localId);
            } else if (visibles != null) {
                fl = " AND s.local_id = ANY(:visibles)";
                pi.put("visibles", visibles.toArray(new Long[0]));
            }
            valorInventario = ejecutar("SELECT coalesce(sum(s.cantidad * c.costo_promedio), 0) FROM saldo s JOIN producto_costo c ON c.negocio_id = s.negocio_id AND c.producto_id = s.producto_id "
                    + "WHERE s.negocio_id = :n AND c.costo_promedio IS NOT NULL" + fl, pi).query(BigDecimal.class).single().setScale(2, RoundingMode.HALF_UP);
        }
        Map<String, Object> pm = new HashMap<>();
        pm.put("n", n);
        String fm = "";
        if (localId != null) {
            fm = " AND l.id = :local";
            pm.put("local", localId);
        } else if (visibles != null) {
            fm = " AND l.id = ANY(:visibles)";
            pm.put("visibles", visibles.toArray(new Long[0]));
        }
        long bajo = ejecutar("""
                SELECT count(*) FROM local l CROSS JOIN producto p
                LEFT JOIN stock_minimo sm ON sm.negocio_id = p.negocio_id AND sm.producto_id = p.id AND sm.local_id = l.id
                LEFT JOIN (SELECT local_id, producto_id, sum(cantidad) AS cantidad FROM saldo WHERE negocio_id = :n GROUP BY 1, 2) s ON s.local_id = l.id AND s.producto_id = p.id
                WHERE l.negocio_id = :n AND l.activo AND p.negocio_id = :n AND NOT p.eliminado AND coalesce(sm.minimo, p.stock_minimo) IS NOT NULL
                  AND coalesce(s.cantidad, 0) <= coalesce(sm.minimo, p.stock_minimo)""" + fm, pm).query(Long.class).single();
        BigDecimal vendido = (BigDecimal) resumen[1];
        BigDecimal devuelto = (BigDecimal) devo[0];
        return new Panel(new LocalDateRango(d, h), localId, (Long) resumen[0], vendido, (BigDecimal) resumen[2], (BigDecimal) resumen[3], (Long) resumen[4], (BigDecimal) resumen[5],
                devuelto, vendido.subtract(devuelto), utilidad, valorInventario, bajo);
    }

    private JdbcClient.StatementSpec ejecutar(String sql, Map<String, Object> params) {
        var q = jdbc.sql(sql);
        for (var e : params.entrySet()) {
            q = q.param(e.getKey(), e.getValue());
        }
        return q;
    }
}
