package ec.stockapp.inventarioventas.inventario;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.importe;
import static ec.stockapp.inventarioventas.comun.Contexto.tiene;

import ec.stockapp.inventarioventas.comun.Pagina;
import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.inventario.Vistas.Documento;
import ec.stockapp.inventarioventas.inventario.Vistas.Movimiento;
import ec.stockapp.inventarioventas.inventario.Vistas.PaginaKardex;
import ec.stockapp.inventarioventas.inventario.Vistas.SaldoLote;
import ec.stockapp.inventarioventas.inventario.Vistas.StockLocal;
import ec.stockapp.inventarioventas.inventario.Vistas.StockProducto;
import ec.stockapp.inventarioventas.inventario.Vistas.Vencimiento;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consultas de stock, kárdex, reposición y caducidad. Sin el permiso de costos, los valores no se envían (RF-27). */
@Service
public class ServicioConsultas {

    private final JdbcClient jdbc;
    private final Motor motor;
    private final Operaciones ops;
    private final Emisor emisor;

    public ServicioConsultas(JdbcClient jdbc, Motor motor, Operaciones ops, Emisor emisor) {
        this.jdbc = jdbc;
        this.motor = motor;
        this.ops = ops;
        this.emisor = emisor;
    }

    private static boolean conCostos() {
        return tiene(Permiso.VER_COSTOS_Y_UTILIDAD);
    }

    // ---------- Documento ----------

    @Transactional(readOnly = true)
    public Documento documento(long n, long id) {
        var d = jdbc.sql("SELECT id, operacion_id, tipo, local_id, local_destino_id, motivo, proveedor, creado_en FROM documento WHERE negocio_id = :n AND id = :id")
                .param("n", n).param("id", id).query((rs, i) -> new Object[] {rs.getLong(1), rs.getObject(2, java.util.UUID.class), rs.getString(3), rs.getLong(4),
                        rs.getObject(5), rs.getString(6), rs.getString(7), rs.getTimestamp(8).toInstant()})
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        boolean costos = conCostos();
        List<Movimiento> movimientos = jdbc.sql("SELECT * FROM movimiento_kardex WHERE negocio_id = :n AND documento_id = :d ORDER BY id").param("n", n).param("d", id)
                .query((rs, i) -> movimiento(rs, costos, null)).list();
        return new Documento((Long) d[0], (java.util.UUID) d[1], (String) d[2], (Long) d[3], (Long) d[4], (String) d[5], (String) d[6], (java.time.Instant) d[7], movimientos);
    }

    private static Movimiento movimiento(ResultSet rs, boolean costos, BigDecimal saldo) throws SQLException {
        return new Movimiento(rs.getLong("id"), rs.getString("tipo"), rs.getLong("producto_id"), rs.getLong("local_id"), rs.getLong("lote_id"), rs.getBigDecimal("cantidad"),
                costos ? rs.getBigDecimal("valor") : null, rs.getBoolean("costo_pendiente"), (Long) rs.getObject("pareja_id"), rs.getLong("usuario_id"),
                rs.getString("motivo"), rs.getTimestamp("fecha").toInstant(), saldo);
    }

    // ---------- Kárdex (BE-64) ----------

    /**
     * Movimientos de un producto (más recientes primero) con el saldo acumulado tras cada uno, filtrados por local y lote, o la
     * lista de entradas sin costo. Se pagina con el id del último movimiento recibido.
     */
    @Transactional(readOnly = true)
    public PaginaKardex kardex(long n, Long productoId, Long localId, Long loteId, boolean sinCosto, LocalDate desde, LocalDate hasta, Long cursor, int limite) {
        if (productoId == null && !sinCosto) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Elige un producto.");
        }
        int lim = Math.max(1, Math.min(limite, 200));
        Set<Long> visibles = ops.localesVisibles();
        if (localId != null && visibles != null && !visibles.contains(localId)) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO, "No tienes asignado ese local.");
        }
        StringBuilder base = new StringBuilder(" FROM movimiento_kardex m WHERE m.negocio_id = :n");
        Map<String, Object> p = new java.util.HashMap<>();
        p.put("n", n);
        if (productoId != null) {
            base.append(" AND m.producto_id = :prod");
            p.put("prod", productoId);
        }
        if (localId != null) {
            base.append(" AND m.local_id = :local");
            p.put("local", localId);
        } else if (visibles != null) {
            base.append(" AND m.local_id = ANY(:locales)");
            p.put("locales", visibles.toArray(new Long[0]));
        }
        if (loteId != null) {
            base.append(" AND m.lote_id = :lote");
            p.put("lote", loteId);
        }
        String saldo = productoId != null ? "sum(m.cantidad) OVER (ORDER BY m.id)" : "NULL::numeric";
        StringBuilder externo = new StringBuilder("SELECT * FROM (SELECT m.*, " + saldo + " AS saldo" + base + ") x WHERE true");
        if (sinCosto) {
            externo.append(" AND x.costo_pendiente AND NOT EXISTS (SELECT 1 FROM costo_completado c WHERE c.negocio_id = x.negocio_id AND c.entrada_id = x.id)");
        }
        if (desde != null) {
            externo.append(" AND x.fecha >= :desde");
            p.put("desde", java.sql.Timestamp.from(desde.atStartOfDay(Motor.ECUADOR).toInstant()));
        }
        if (hasta != null) {
            externo.append(" AND x.fecha < :hasta");
            p.put("hasta", java.sql.Timestamp.from(hasta.plusDays(1).atStartOfDay(Motor.ECUADOR).toInstant()));
        }
        if (cursor != null) {
            externo.append(" AND x.id < :cursor");
            p.put("cursor", cursor);
        }
        externo.append(" ORDER BY x.id DESC LIMIT ").append(lim + 1);
        var consulta = jdbc.sql(externo.toString());
        for (var e : p.entrySet()) {
            consulta = consulta.param(e.getKey(), e.getValue());
        }
        boolean costos = conCostos();
        List<Movimiento> items = new ArrayList<>(consulta.query((rs, i) -> movimiento(rs, costos, rs.getBigDecimal("saldo"))).list());
        Long siguiente = null;
        if (items.size() > lim) {
            items = new ArrayList<>(items.subList(0, lim));
            siguiente = items.get(items.size() - 1).id();
        }
        return new PaginaKardex(items, siguiente);
    }

    // ---------- Stock ----------

    @Transactional(readOnly = true)
    public StockProducto stockDeProducto(long n, long productoId) {
        String nombre = jdbc.sql("SELECT nombre FROM producto WHERE negocio_id = :n AND id = :id AND NOT eliminado").param("n", n).param("id", productoId).query(String.class)
                .optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        Set<Long> visibles = ops.localesVisibles();
        LocalDate hoy = motor.hoy();
        List<SaldoLote> saldos = jdbc.sql("""
                SELECT s.local_id, s.lote_id, l.codigo, l.caducidad, s.cantidad, l.implicito FROM saldo s JOIN lote l ON l.negocio_id = s.negocio_id AND l.id = s.lote_id
                WHERE s.negocio_id = :n AND s.producto_id = :p AND s.cantidad > 0 ORDER BY s.local_id, l.caducidad NULLS LAST, l.id
                """).param("n", n).param("p", productoId).query((rs, i) -> {
                    Date cad = rs.getDate(4);
                    return new SaldoLote(rs.getLong(1), rs.getLong(2), rs.getBoolean(6) ? null : rs.getString(3), cad == null ? null : cad.toLocalDate(),
                            cad != null && cad.toLocalDate().isBefore(hoy), rs.getBigDecimal(5));
                }).list().stream().filter(s -> visibles == null || visibles.contains(s.localId())).toList();
        BigDecimal total = saldos.stream().map(SaldoLote::cantidad).reduce(BigDecimal.ZERO, BigDecimal::add);
        var costo = jdbc.sql("SELECT costo_promedio, valor_acumulado FROM producto_costo WHERE negocio_id = :n AND producto_id = :p").param("n", n).param("p", productoId)
                .query((rs, i) -> new BigDecimal[] {rs.getBigDecimal(1), rs.getBigDecimal(2)}).optional().orElse(new BigDecimal[] {null, null});
        boolean costos = conCostos();
        return new StockProducto(productoId, nombre, total, costos ? costo[0] : null, costos ? costo[1] : null, saldos);
    }

    /** Existencias de cada producto en un local, con su mínimo y si ya llegó a él. */
    @Transactional(readOnly = true)
    public Pagina<StockLocal> stockDelLocal(long n, long localId, boolean soloReponer, String q, int pagina, int tamano) {
        verLocal(localId);
        int tam = Math.max(1, Math.min(tamano, 200));
        int pag = Math.max(0, pagina);
        boolean conTexto = q != null && !q.isBlank();
        String patron = conTexto ? "%" + java.text.Normalizer.normalize(q.trim().toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" : null;
        String desde = """
                FROM producto p JOIN unidad u ON u.negocio_id = p.negocio_id AND u.id = p.unidad_id
                LEFT JOIN (SELECT producto_id, sum(cantidad) AS cantidad FROM saldo WHERE negocio_id = :n AND local_id = :l GROUP BY producto_id) s ON s.producto_id = p.id
                LEFT JOIN stock_minimo sm ON sm.negocio_id = p.negocio_id AND sm.producto_id = p.id AND sm.local_id = :l
                CROSS JOIN LATERAL (SELECT coalesce(sm.minimo, p.stock_minimo) AS minimo, coalesce(s.cantidad, 0) AS cantidad) v
                WHERE p.negocio_id = :n AND NOT p.eliminado
                """ + (conTexto ? " AND translate(lower(p.nombre), 'áéíóúüñ', 'aeiouun') LIKE :patron" : "")
                + (soloReponer ? " AND v.minimo IS NOT NULL AND v.cantidad <= v.minimo" : "");
        var consulta = jdbc.sql("SELECT p.id, p.nombre, u.abreviatura, v.cantidad, v.minimo " + desde + " ORDER BY translate(lower(p.nombre), 'áéíóúüñ', 'aeiouun'), p.id LIMIT :lim OFFSET :off")
                .param("n", n).param("l", localId).param("lim", tam).param("off", (long) pag * tam);
        var conteo = jdbc.sql("SELECT count(*) " + desde).param("n", n).param("l", localId);
        if (conTexto) {
            consulta = consulta.param("patron", patron);
            conteo = conteo.param("patron", patron);
        }
        List<StockLocal> items = consulta.query((rs, i) -> {
            BigDecimal minimo = rs.getBigDecimal(5);
            BigDecimal cantidad = rs.getBigDecimal(4);
            return new StockLocal(rs.getLong(1), rs.getString(2), rs.getString(3), cantidad, minimo, minimo != null && cantidad.compareTo(minimo) <= 0);
        }).list();
        return new Pagina<>(items, conteo.query(Long.class).single(), pag, tam);
    }

    private void verLocal(long localId) {
        Set<Long> visibles = ops.localesVisibles();
        if (visibles != null && !visibles.contains(localId)) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO, "No tienes asignado ese local.");
        }
    }

    // ---------- Stock mínimo (BE-65) ----------

    @Transactional
    public void definirMinimo(long n, Long productoId, Long localId, BigDecimal minimo) {
        ec.stockapp.inventarioventas.comun.Contexto.exigir(Permiso.DEFINIR_STOCK_MINIMO_Y_LOTES);
        if (productoId == null || localId == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Faltan el producto y el local.");
        }
        ops.producto(n, productoId);
        ops.exigirLocal(n, localId, true);
        if (minimo == null) {
            jdbc.sql("DELETE FROM stock_minimo WHERE negocio_id = :n AND producto_id = :p AND local_id = :l").param("n", n).param("p", productoId).param("l", localId).update();
        } else {
            BigDecimal m = importe(minimo);
            if (m.signum() < 0) {
                throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "El mínimo no puede ser negativo.");
            }
            jdbc.sql("""
                    INSERT INTO stock_minimo (negocio_id, producto_id, local_id, minimo) VALUES (:n, :p, :l, :m)
                    ON CONFLICT (negocio_id, producto_id, local_id) DO UPDATE SET minimo = EXCLUDED.minimo
                    """).param("n", n).param("p", productoId).param("l", localId).param("m", m).update();
        }
        emisor.accion(n, actor(), "STOCK_MINIMO_DEFINIDO", Map.of("productoId", productoId, "localId", localId));
    }

    // ---------- Caducidad (BE-67) ----------

    @Transactional(readOnly = true)
    public int diasDeAviso(long n) {
        return jdbc.sql("SELECT dias_aviso_caducidad FROM negocio_config WHERE negocio_id = :n").param("n", n).query(Integer.class).optional().orElse(30);
    }

    @Transactional
    public int definirDiasDeAviso(long n, Integer dias) {
        ec.stockapp.inventarioventas.comun.Contexto.exigir(Permiso.DEFINIR_STOCK_MINIMO_Y_LOTES);
        if (dias == null || dias < 1 || dias > 365) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El plazo de aviso va de 1 a 365 días.");
        }
        if (jdbc.sql("UPDATE negocio_config SET dias_aviso_caducidad = :d WHERE negocio_id = :n").param("d", dias).param("n", n).update() == 0) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        emisor.accion(n, actor(), "AVISO_CADUCIDAD_CAMBIADO", Map.of("dias", dias));
        return dias;
    }

    /** Lotes con existencias que ya vencieron o vencen dentro del plazo de aviso, solo los que tienen fecha. */
    @Transactional(readOnly = true)
    public List<Vencimiento> vencimientos(long n, Long localId, Integer dias) {
        if (localId != null) {
            verLocal(localId);
        }
        Set<Long> visibles = ops.localesVisibles();
        int plazo = dias != null ? Math.max(0, Math.min(dias, 3650)) : diasDeAviso(n);
        LocalDate hoy = motor.hoy();
        return jdbc.sql("""
                SELECT p.id, p.nombre, s.local_id, l.id, l.codigo, l.caducidad, s.cantidad
                FROM saldo s JOIN lote l ON l.negocio_id = s.negocio_id AND l.id = s.lote_id JOIN producto p ON p.negocio_id = s.negocio_id AND p.id = s.producto_id
                WHERE s.negocio_id = :n AND s.cantidad > 0 AND l.caducidad IS NOT NULL AND l.caducidad <= :limite AND NOT p.eliminado
                  AND (CAST(:local AS bigint) IS NULL OR s.local_id = :local)
                ORDER BY l.caducidad, p.id, s.local_id
                """).param("n", n).param("limite", Date.valueOf(hoy.plusDays(plazo))).param("local", localId)
                .query((rs, i) -> {
                    LocalDate cad = rs.getDate(6).toLocalDate();
                    return new Vencimiento(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getString(5), cad, ChronoUnit.DAYS.between(hoy, cad),
                            cad.isBefore(hoy), rs.getBigDecimal(7));
                }).list().stream().filter(v -> visibles == null || visibles.contains(v.localId())).toList();
    }
}
