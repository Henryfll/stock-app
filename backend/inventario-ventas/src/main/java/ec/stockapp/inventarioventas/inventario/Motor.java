package ec.stockapp.inventarioventas.inventario;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Las operaciones de bajo nivel del kárdex. Todo lo que cambia stock pasa por aquí, dentro de la transacción de quien
 * llama, y siempre en este orden: bloquear el costo del producto (que serializa los movimientos de ese producto),
 * mover saldos y registrar el movimiento. Quien llame debe procesar los productos en orden ascendente de id para no
 * generar interbloqueos entre documentos con varios productos.
 */
@Component
public class Motor {

    public static final ZoneId ECUADOR = ZoneId.of("America/Guayaquil");
    public static final BigDecimal CIEN = BigDecimal.valueOf(100);

    /** Costo del producto en el instante de la operación. {@code promedio} nulo es "no disponible". */
    public record Costo(BigDecimal total, BigDecimal promedio, BigDecimal valor) {

        /** Valor de {@code q} unidades al promedio vigente; nulo si el producto nunca tuvo costo. */
        public BigDecimal valorDe(BigDecimal q) {
            return promedio == null ? null : q.multiply(promedio).setScale(2, RoundingMode.HALF_UP);
        }

        /** Tras sacar {@code q} unidades al promedio vigente. Con stock cero el valor acumulado se reinicia (sin residuos de redondeo). */
        public Costo sinSalida(BigDecimal q) {
            BigDecimal t = total.subtract(q);
            BigDecimal v = t.signum() == 0 ? BigDecimal.ZERO.setScale(2) : valor.subtract(valorDe(q) == null ? BigDecimal.ZERO : valorDe(q));
            return new Costo(t, promedio, v);
        }
    }

    /** Cantidad tomada de un lote. */
    public record Toma(long loteId, BigDecimal cantidad) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Clock reloj;
    private final ec.stockapp.inventarioventas.eventos.Emisor emisor;

    public Motor(JdbcClient jdbc, TransactionTemplate tx, Clock reloj, ec.stockapp.inventarioventas.eventos.Emisor emisor) {
        this.emisor = emisor;
        this.jdbc = jdbc;
        this.tx = tx;
        this.reloj = reloj;
    }

    public LocalDate hoy() {
        return reloj.instant().atZone(ECUADOR).toLocalDate();
    }

    /** Ejecuta en una transacción y reintenta una vez ante interbloqueo o fallo de serialización (sección 6.4). */
    public <T> T transaccion(Supplier<T> trabajo) {
        try {
            return tx.execute(e -> trabajo.get());
        } catch (ConcurrencyFailureException primera) {
            return tx.execute(e -> trabajo.get());
        }
    }

    // ---------- Documentos ----------

    /** Primera sentencia de la transacción: si la operación ya existe devuelve vacío y el llamador devuelve el original. */
    public java.util.Optional<Long> abrirDocumento(long n, UUID operacionId, String tipo, long localId, Long destinoId, String motivo, String proveedor,
            Long conteoId, long usuario) {
        return jdbc.sql("""
                INSERT INTO documento (negocio_id, operacion_id, tipo, local_id, local_destino_id, motivo, proveedor, conteo_id, creado_por)
                VALUES (:n, :op, :tipo, :local, :destino, :motivo, :proveedor, :conteo, :usuario)
                ON CONFLICT (negocio_id, operacion_id) DO NOTHING RETURNING id
                """).param("n", n).param("op", operacionId).param("tipo", tipo).param("local", localId).param("destino", destinoId).param("motivo", motivo)
                .param("proveedor", proveedor).param("conteo", conteoId).param("usuario", usuario).query(Long.class).optional();
    }

    public long linea(long n, long documentoId, long productoId, Long presentacionId, BigDecimal ingresada, BigDecimal base, BigDecimal costoIngresado) {
        return jdbc.sql("""
                INSERT INTO documento_linea (negocio_id, documento_id, producto_id, presentacion_id, cantidad_ingresada, cantidad_base, costo_ingresado)
                VALUES (:n, :d, :p, :pr, :i, :b, :c) RETURNING id
                """).param("n", n).param("d", documentoId).param("p", productoId).param("pr", presentacionId).param("i", ingresada).param("b", base)
                .param("c", costoIngresado).query(Long.class).single();
    }

    // ---------- Costo ----------

    /** Bloquea la fila de costo del producto (la crea si no existe): serializa todos los movimientos de ese producto. */
    public Costo bloquearCosto(long n, long productoId) {
        jdbc.sql("INSERT INTO producto_costo (negocio_id, producto_id) VALUES (:n, :p) ON CONFLICT DO NOTHING").param("n", n).param("p", productoId).update();
        return jdbc.sql("SELECT cantidad_total, costo_promedio, valor_acumulado FROM producto_costo WHERE negocio_id = :n AND producto_id = :p FOR UPDATE")
                .param("n", n).param("p", productoId)
                .query((rs, i) -> new Costo(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3))).single();
    }

    public void guardarCosto(long n, long productoId, Costo c) {
        jdbc.sql("UPDATE producto_costo SET cantidad_total = :t, costo_promedio = :p, valor_acumulado = :v WHERE negocio_id = :n AND producto_id = :pr")
                .param("t", c.total()).param("p", c.promedio()).param("v", c.valor()).param("n", n).param("pr", productoId).update();
    }

    // ---------- Lotes ----------

    /** El lote "sin lote" de los productos que no controlan lotes: todo movimiento siempre tiene lote. */
    public long loteImplicito(long n, long productoId) {
        jdbc.sql("INSERT INTO lote (negocio_id, producto_id, codigo, implicito) VALUES (:n, :p, 'SIN LOTE', true) ON CONFLICT DO NOTHING")
                .param("n", n).param("p", productoId).update();
        return jdbc.sql("SELECT id FROM lote WHERE negocio_id = :n AND producto_id = :p AND implicito").param("n", n).param("p", productoId)
                .query(Long.class).single();
    }

    /** Busca el lote por código o lo crea; un lote existente no cambia de fecha de caducidad. */
    public long lote(long n, long productoId, String codigo, LocalDate caducidad) {
        jdbc.sql("INSERT INTO lote (negocio_id, producto_id, codigo, caducidad) VALUES (:n, :p, :c, :cad) ON CONFLICT (negocio_id, producto_id, codigo) DO NOTHING")
                .param("n", n).param("p", productoId).param("c", codigo).param("cad", caducidad == null ? null : Date.valueOf(caducidad)).update();
        var fila = jdbc.sql("SELECT id, caducidad FROM lote WHERE negocio_id = :n AND producto_id = :p AND codigo = :c AND NOT implicito")
                .param("n", n).param("p", productoId).param("c", codigo).query((rs, i) -> new Object[] {rs.getLong(1), rs.getDate(2)}).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.CONFLICTO, "El lote " + codigo + " no es válido."));
        Date existente = (Date) fila[1];
        if (caducidad != null && (existente == null || !existente.toLocalDate().equals(caducidad))) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "El lote " + codigo + " ya existe con otra fecha de caducidad.");
        }
        return (Long) fila[0];
    }

    // ---------- Saldos y movimientos ----------

    public void sumarSaldo(long n, long localId, long productoId, long loteId, BigDecimal q) {
        jdbc.sql("""
                INSERT INTO saldo (negocio_id, local_id, producto_id, lote_id, cantidad) VALUES (:n, :l, :p, :lote, :q)
                ON CONFLICT (negocio_id, local_id, lote_id) DO UPDATE SET cantidad = saldo.cantidad + EXCLUDED.cantidad
                """).param("n", n).param("l", localId).param("p", productoId).param("lote", loteId).param("q", q).update();
    }

    /**
     * Descuenta {@code q} del local eligiendo lotes: el elegido por el usuario o, si no, el de caducidad más cercana con los
     * lotes sin fecha al final (regla 17). Los vencidos se excluyen salvo que {@code incluirVencidos} (la baja puede sacarlos).
     * Si no alcanza, lanza {@code STOCK_INSUFICIENTE} y quien llama revierte toda la transacción: nunca queda una salida parcial.
     */
    public List<Toma> descontar(long n, long localId, long productoId, BigDecimal q, Long loteElegido, boolean incluirVencidos, String nombreProducto) {
        BigDecimal pendiente = q;
        List<Toma> tomas = new ArrayList<>();
        for (int intento = 0; intento < 5 && pendiente.signum() > 0; intento++) {
            var candidatos = jdbc.sql("""
                    SELECT s.id, s.lote_id, s.cantidad FROM saldo s JOIN lote l ON l.negocio_id = s.negocio_id AND l.id = s.lote_id
                    WHERE s.negocio_id = :n AND s.local_id = :local AND s.producto_id = :p AND s.cantidad > 0
                      AND (CAST(:lote AS bigint) IS NULL OR s.lote_id = :lote)
                      AND (:vencidos OR l.caducidad IS NULL OR l.caducidad >= :hoy)
                    ORDER BY l.caducidad NULLS LAST, l.id
                    """).param("n", n).param("local", localId).param("p", productoId).param("lote", loteElegido).param("vencidos", incluirVencidos)
                    .param("hoy", Date.valueOf(hoy())).query((rs, i) -> new Object[] {rs.getLong(1), rs.getLong(2), rs.getBigDecimal(3)}).list();
            if (candidatos.isEmpty()) {
                break;
            }
            for (Object[] c : candidatos) {
                if (pendiente.signum() == 0) {
                    break;
                }
                BigDecimal toma = pendiente.min((BigDecimal) c[2]);
                // Sentencia condicional: nunca deja el saldo negativo, aunque otro proceso haya tocado el lote.
                boolean ok = jdbc.sql("UPDATE saldo SET cantidad = cantidad - :q WHERE negocio_id = :n AND id = :id AND cantidad >= :q RETURNING cantidad")
                        .param("q", toma).param("n", n).param("id", c[0]).query(BigDecimal.class).optional().isPresent();
                if (!ok) {
                    break; // otro proceso lo cambió: se releen los saldos y se continúa con el siguiente lote
                }
                tomas.add(new Toma((Long) c[1], toma));
                pendiente = pendiente.subtract(toma);
            }
        }
        if (pendiente.signum() > 0) {
            throw new ErrorNegocio(CodigoError.STOCK_INSUFICIENTE, "No hay stock suficiente de " + nombreProducto + " en este local.",
                    java.util.Map.of("productoId", productoId, "disponible", q.subtract(pendiente)));
        }
        return tomas;
    }

    public long movimiento(long n, long documentoId, Long lineaId, long productoId, long localId, long loteId, String tipo, BigDecimal cantidad,
            BigDecimal valor, boolean costoPendiente, Long parejaId, long usuario, String motivo) {
        return movimiento(n, documentoId, lineaId, productoId, localId, loteId, tipo, cantidad, valor, costoPendiente, parejaId, null, usuario, motivo);
    }

    /** {@code revierteId}: el movimiento original que este deshace en parte o del todo (anulaciones y devoluciones). */
    public long movimiento(long n, long documentoId, Long lineaId, long productoId, long localId, long loteId, String tipo, BigDecimal cantidad,
            BigDecimal valor, boolean costoPendiente, Long parejaId, Long revierteId, long usuario, String motivo) {
        long id = jdbc.sql("""
                INSERT INTO movimiento_kardex (negocio_id, documento_id, linea_id, producto_id, local_id, lote_id, tipo, cantidad, valor,
                                               costo_pendiente, pareja_id, revierte_id, usuario_id, motivo)
                VALUES (:n, :d, :li, :p, :l, :lote, :tipo, :q, :v, :pend, :pareja, :revierte, :u, :motivo) RETURNING id
                """).param("n", n).param("d", documentoId).param("li", lineaId).param("p", productoId).param("l", localId).param("lote", loteId)
                .param("tipo", tipo).param("q", cantidad).param("v", valor).param("pend", costoPendiente).param("pareja", parejaId).param("revierte", revierteId).param("u", usuario)
                .param("motivo", motivo).query(Long.class).single();
        java.util.Map<String, Object> datos = new java.util.LinkedHashMap<>();
        datos.put("movimientoId", id);
        datos.put("documentoId", documentoId);
        datos.put("productoId", productoId);
        datos.put("localId", localId);
        datos.put("loteId", loteId);
        datos.put("tipo", tipo);
        datos.put("cantidad", cantidad);
        datos.put("valor", valor);
        datos.put("costoPendiente", costoPendiente);
        datos.put("revierteId", revierteId);
        emisor.negocio(ec.stockapp.contratos.eventos.TiposEvento.MOVIMIENTO_REGISTRADO, n, datos);
        return id;
    }

    /** Código de lote automático de una entrada sin lote digitado: uno por producto y día. */
    public String loteAutomatico() {
        return "AUTO-" + hoy().toString().replace("-", "");
    }
}
