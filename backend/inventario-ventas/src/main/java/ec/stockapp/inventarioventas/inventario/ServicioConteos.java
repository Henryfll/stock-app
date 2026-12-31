package ec.stockapp.inventarioventas.inventario;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.exigir;
import static ec.stockapp.inventarioventas.comun.Contexto.opcional;
import static ec.stockapp.inventarioventas.comun.Contexto.tiene;

import ec.stockapp.inventarioventas.eventos.Emisor;
import ec.stockapp.inventarioventas.inventario.Motor.Costo;
import ec.stockapp.inventarioventas.inventario.Operaciones.Pres;
import ec.stockapp.inventarioventas.inventario.Operaciones.Prod;
import ec.stockapp.inventarioventas.inventario.Vistas.Conteo;
import ec.stockapp.inventarioventas.inventario.Vistas.ConteoNuevo;
import ec.stockapp.inventarioventas.inventario.Vistas.DetalleConteo;
import ec.stockapp.inventarioventas.inventario.Vistas.Documento;
import ec.stockapp.inventarioventas.inventario.Vistas.LineaConteo;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Conteos físicos (BE-66, regla 5). Lo contado se compara con lo que el kárdex registraba a la hora de corte del conteo, no con
 * el saldo de ahora, de modo que las ventas hechas mientras se cuenta no crean diferencias falsas. Al aprobar se aplica la
 * diferencia como un movimiento de ajuste, sin deshacer lo ocurrido después del corte.
 */
@Service
public class ServicioConteos {

    private final JdbcClient jdbc;
    private final Motor motor;
    private final Operaciones ops;
    private final Emisor emisor;
    private final ServicioConsultas consultas;

    public ServicioConteos(JdbcClient jdbc, Motor motor, Operaciones ops, Emisor emisor, ServicioConsultas consultas) {
        this.jdbc = jdbc;
        this.motor = motor;
        this.ops = ops;
        this.emisor = emisor;
        this.consultas = consultas;
    }

    public Conteo iniciar(long n, ConteoNuevo c) {
        exigir(Permiso.HACER_CONTEOS);
        ops.exigirLocal(n, c.localId(), true);
        String nota = opcional(c.nota(), "La nota", 250);
        long id = motor.transaccion(() -> {
            long nuevo = jdbc.sql("INSERT INTO conteo (negocio_id, local_id, nota, creado_por) VALUES (:n, :l, :nota, :u) RETURNING id")
                    .param("n", n).param("l", c.localId()).param("nota", nota).param("u", actor()).query(Long.class).single();
            emisor.accion(n, actor(), "CONTEO_INICIADO", Map.of("conteoId", nuevo, "localId", c.localId()));
            return nuevo;
        });
        return ver(n, id);
    }

    private record Cabecera(long id, long localId, String estado, java.time.Instant corte, String nota, Long documentoId) {
    }

    private Cabecera cabecera(long n, long id, boolean bloquear) {
        Cabecera c = jdbc.sql("SELECT id, local_id, estado, hora_corte, nota, documento_id FROM conteo WHERE negocio_id = :n AND id = :id" + (bloquear ? " FOR UPDATE" : ""))
                .param("n", n).param("id", id).query((rs, i) -> new Cabecera(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getTimestamp(4).toInstant(), rs.getString(5),
                        (Long) rs.getObject(6))).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO));
        var ctx = ec.stockapp.kernel.seguridad.ContextoActual.requerido();
        if (!ctx.esDueno() && !ctx.puedeOperarEnLocal(c.localId())) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        return c;
    }

    /** Agrega o corrige lo contado de un ítem: {@code sumar} acumula (cada escaneo suma uno), si no, reemplaza. */
    public Conteo contar(long n, long conteoId, LineaConteo l) {
        exigir(Permiso.HACER_CONTEOS);
        Cabecera c = cabecera(n, conteoId, false);
        Prod p = ops.producto(n, l.productoId());
        Pres pr = ops.presentacion(n, p.id(), l.presentacionId());
        BigDecimal ingresada = l.cantidad() == null ? null : ec.stockapp.inventarioventas.comun.Contexto.importe(l.cantidad());
        if (ingresada == null || ingresada.signum() < 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "Lo contado no puede ser negativo.");
        }
        BigDecimal contado = pr == null ? ingresada : ingresada.multiply(pr.equivalencia()).setScale(2, java.math.RoundingMode.HALF_UP);
        boolean sumar = Boolean.TRUE.equals(l.sumar());
        motor.transaccion(() -> {
            Cabecera actual = cabecera(n, conteoId, true);
            if (!"ABIERTO".equals(actual.estado())) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Este conteo ya no admite cambios.");
            }
            long lote;
            if (p.controlaLotes()) {
                if (l.loteId() == null) {
                    throw new ErrorNegocio(CodigoError.VALIDACION, "Este producto controla lotes: indica el lote contado.");
                }
                lote = jdbc.sql("SELECT id FROM lote WHERE negocio_id = :n AND id = :l AND producto_id = :p AND NOT implicito").param("n", n).param("l", l.loteId())
                        .param("p", p.id()).query(Long.class).optional().orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "El lote no existe."));
            } else {
                lote = motor.loteImplicito(n, p.id());
            }
            jdbc.sql("""
                    INSERT INTO conteo_linea (negocio_id, conteo_id, producto_id, lote_id, contado) VALUES (:n, :c, :p, :l, :q)
                    ON CONFLICT (negocio_id, conteo_id, producto_id, lote_id)
                    DO UPDATE SET contado = CASE WHEN :sumar THEN conteo_linea.contado + EXCLUDED.contado ELSE EXCLUDED.contado END
                    """).param("n", n).param("c", conteoId).param("p", p.id()).param("l", lote).param("q", contado).param("sumar", sumar).update();
            return null;
        });
        return ver(n, c.id());
    }

    /** Quien cuenta pero no aprueba envía el conteo; quien aprueba lo aplica directamente. */
    public Conteo enviar(long n, long conteoId) {
        exigir(Permiso.HACER_CONTEOS);
        motor.transaccion(() -> {
            Cabecera c = cabecera(n, conteoId, true);
            if (!"ABIERTO".equals(c.estado())) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Este conteo ya no admite cambios.");
            }
            jdbc.sql("UPDATE conteo SET estado = 'ENVIADO', version_objeto = version_objeto + 1 WHERE negocio_id = :n AND id = :id").param("n", n).param("id", conteoId).update();
            return null;
        });
        return ver(n, conteoId);
    }

    public Conteo cancelar(long n, long conteoId) {
        exigir(Permiso.HACER_CONTEOS);
        motor.transaccion(() -> {
            Cabecera c = cabecera(n, conteoId, true);
            if ("APROBADO".equals(c.estado()) || "CANCELADO".equals(c.estado())) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Este conteo ya terminó.");
            }
            jdbc.sql("UPDATE conteo SET estado = 'CANCELADO', version_objeto = version_objeto + 1 WHERE negocio_id = :n AND id = :id").param("n", n).param("id", conteoId).update();
            emisor.accion(n, actor(), "CONTEO_CANCELADO", Map.of("conteoId", conteoId));
            return null;
        });
        return ver(n, conteoId);
    }

    /** Conteos recientes sin sus líneas, del más nuevo al más viejo; quien no es dueño solo ve los de sus locales. */
    public List<Conteo> listar(long n, String estado) {
        exigir(Permiso.HACER_CONTEOS);
        var ctx = ec.stockapp.kernel.seguridad.ContextoActual.requerido();
        return jdbc.sql("""
                SELECT id, local_id, estado, hora_corte, nota, documento_id FROM conteo
                WHERE negocio_id = :n AND (CAST(:estado AS text) IS NULL OR estado = :estado)
                ORDER BY id DESC LIMIT 100
                """).param("n", n).param("estado", estado == null || estado.isBlank() ? null : estado.trim().toUpperCase(java.util.Locale.ROOT))
                .query((rs, i) -> new Conteo(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getTimestamp(4).toInstant(), rs.getString(5), (Long) rs.getObject(6), List.<DetalleConteo>of()))
                .list().stream().filter(c -> ctx.esDueno() || ctx.puedeOperarEnLocal(c.localId())).toList();
    }

    public Conteo ver(long n, long conteoId) {
        Cabecera c = cabecera(n, conteoId, false);
        boolean costos = tiene(Permiso.VER_COSTOS_Y_UTILIDAD);
        List<DetalleConteo> lineas = detalle(n, c);
        return new Conteo(c.id(), c.localId(), c.estado(), c.corte(), c.nota(), c.documentoId(), lineas);
    }

    private List<DetalleConteo> detalle(long n, Cabecera c) {
        return jdbc.sql("""
                SELECT cl.producto_id, p.nombre, cl.lote_id, l.codigo, l.implicito, cl.contado,
                       coalesce((SELECT sum(m.cantidad) FROM movimiento_kardex m
                                 WHERE m.negocio_id = cl.negocio_id AND m.producto_id = cl.producto_id AND m.local_id = :local AND m.lote_id = cl.lote_id
                                   AND m.fecha <= :corte), 0) AS esperado
                FROM conteo_linea cl JOIN producto p ON p.negocio_id = cl.negocio_id AND p.id = cl.producto_id
                JOIN lote l ON l.negocio_id = cl.negocio_id AND l.id = cl.lote_id
                WHERE cl.negocio_id = :n AND cl.conteo_id = :c ORDER BY cl.producto_id, cl.lote_id
                """).param("n", n).param("c", c.id()).param("local", c.localId()).param("corte", java.sql.Timestamp.from(c.corte()))
                .query((rs, i) -> {
                    BigDecimal contado = rs.getBigDecimal("contado");
                    BigDecimal esperado = rs.getBigDecimal("esperado");
                    return new DetalleConteo(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getBoolean(5) ? null : rs.getString(4), contado, esperado,
                            contado.subtract(esperado));
                }).list();
    }

    /**
     * Aplica las diferencias como movimientos de ajuste. Si el ajuste dejara el saldo actual en negativo se rechaza todo y se pide
     * repetir el conteo de ese ítem (sección 6.5). Idempotente por {@code operacionId}.
     */
    public Documento aprobar(long n, long conteoId, UUID operacionId) {
        exigir(Permiso.APROBAR_AJUSTES_DE_CONTEO);
        if (operacionId == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Falta el identificador de la operación.");
        }
        long usuario = actor();
        return motor.transaccion(() -> {
            Cabecera c = cabecera(n, conteoId, true);
            var existente = jdbc.sql("SELECT id, tipo, conteo_id FROM documento WHERE negocio_id = :n AND operacion_id = :op").param("n", n).param("op", operacionId)
                    .query((rs, i) -> new Object[] {rs.getLong(1), rs.getString(2), rs.getObject(3)}).optional();
            if (existente.isPresent()) {
                if (!"AJUSTE_CONTEO".equals(existente.get()[1]) || !Long.valueOf(conteoId).equals(existente.get()[2])) {
                    throw new ErrorNegocio(CodigoError.CONFLICTO, "Ese identificador de operación ya se usó en otro documento.");
                }
                return consultas.documento(n, (Long) existente.get()[0]);
            }
            if ("APROBADO".equals(c.estado()) || "CANCELADO".equals(c.estado())) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Este conteo ya terminó.");
            }
            long doc = motor.abrirDocumento(n, operacionId, "AJUSTE_CONTEO", c.localId(), null, "Ajuste por conteo " + conteoId, null, conteoId, usuario).orElseThrow();
            List<DetalleConteo> lineas = new ArrayList<>(detalle(n, c));
            lineas.sort(Comparator.comparingLong(DetalleConteo::productoId).thenComparingLong(DetalleConteo::loteId)); // orden de bloqueo
            int ajustes = 0;
            for (DetalleConteo l : lineas) {
                BigDecimal dif = l.diferencia();
                if (dif.signum() == 0) {
                    continue;
                }
                ajustes++;
                Costo costo = motor.bloquearCosto(n, l.productoId());
                BigDecimal abs = dif.abs();
                if (dif.signum() > 0) {
                    BigDecimal valor = costo.valorDe(abs);
                    motor.sumarSaldo(n, c.localId(), l.productoId(), l.loteId(), abs);
                    motor.movimiento(n, doc, null, l.productoId(), c.localId(), l.loteId(), "AJUSTE_CONTEO", abs, valor, false, null, usuario, "Sobrante de conteo");
                    motor.guardarCosto(n, l.productoId(), new Costo(costo.total().add(abs), costo.promedio(), valor == null ? costo.valor() : costo.valor().add(valor)));
                } else {
                    List<Motor.Toma> tomas;
                    try {
                        tomas = motor.descontar(n, c.localId(), l.productoId(), abs, l.loteId(), true, l.producto());
                    } catch (ErrorNegocio e) {
                        throw new ErrorNegocio(CodigoError.CONFLICTO, "Mientras se contaba, el stock de «" + l.producto()
                                + "» bajó y el ajuste lo dejaría en negativo. Repite el conteo de ese producto.");
                    }
                    for (Motor.Toma t : tomas) {
                        motor.movimiento(n, doc, null, l.productoId(), c.localId(), t.loteId(), "AJUSTE_CONTEO", t.cantidad().negate(), costo.valorDe(t.cantidad()), false, null,
                                usuario, "Faltante de conteo");
                    }
                    motor.guardarCosto(n, l.productoId(), costo.sinSalida(abs));
                }
            }
            jdbc.sql("UPDATE conteo SET estado = 'APROBADO', aprobado_por = :u, documento_id = :d, version_objeto = version_objeto + 1 WHERE negocio_id = :n AND id = :id")
                    .param("u", usuario).param("d", doc).param("n", n).param("id", conteoId).update();
            emisor.accion(n, usuario, "CONTEO_APROBADO", Map.of("conteoId", conteoId, "documentoId", doc, "ajustes", ajustes));
            return consultas.documento(n, doc);
        });
    }
}
