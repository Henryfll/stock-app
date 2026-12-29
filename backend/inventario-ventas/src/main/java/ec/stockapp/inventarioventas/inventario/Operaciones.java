package ec.stockapp.inventarioventas.inventario;

import static ec.stockapp.inventarioventas.comun.Contexto.importe;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.ContextoActual;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Validaciones y conversiones compartidas por entradas, bajas, transferencias y conteos. */
@Component
public class Operaciones {

    public record Prod(long id, String nombre, boolean controlaLotes) {
    }

    public record Pres(long id, BigDecimal equivalencia, boolean paraCompra, boolean paraVenta) {
    }

    private final JdbcClient jdbc;

    public Operaciones(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Prod producto(long n, Long id) {
        if (id == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Falta el producto de una línea.");
        }
        return jdbc.sql("SELECT id, nombre, controla_lotes FROM producto WHERE negocio_id = :n AND id = :id AND NOT eliminado").param("n", n).param("id", id)
                .query((rs, i) -> new Prod(rs.getLong(1), rs.getString(2), rs.getBoolean(3))).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "El producto " + id + " no existe."));
    }

    /** La presentación activa de ese producto, o nulo si no se eligió ninguna. */
    public Pres presentacion(long n, long productoId, Long id) {
        if (id == null) {
            return null;
        }
        return jdbc.sql("SELECT id, equivalencia, para_compra, para_venta FROM presentacion WHERE negocio_id = :n AND id = :id AND producto_id = :p AND activa")
                .param("n", n).param("id", id).param("p", productoId)
                .query((rs, i) -> new Pres(rs.getLong(1), rs.getBigDecimal(2), rs.getBoolean(3), rs.getBoolean(4))).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.VALIDACION, "La presentación no existe o está desactivada."));
    }

    /** Cantidad positiva con a lo sumo 2 decimales. */
    public BigDecimal cantidad(BigDecimal valor) {
        if (valor == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Falta la cantidad de una línea.");
        }
        BigDecimal q = importe(valor);
        if (q.signum() <= 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "La cantidad debe ser mayor que cero.");
        }
        return q;
    }

    /** Convierte a unidad base: el stock, el costo y el kárdex siempre se llevan en ella. */
    public BigDecimal base(BigDecimal ingresada, Pres presentacion) {
        BigDecimal b = presentacion == null ? ingresada : ingresada.multiply(presentacion.equivalencia()).setScale(2, RoundingMode.HALF_UP);
        if (b.signum() <= 0) {
            throw new ErrorNegocio(CodigoError.VALOR_INVALIDO, "La cantidad es demasiado pequeña.");
        }
        return b;
    }

    /** El local debe existir y estar activo; quien no es dueño solo opera en sus locales asignados. */
    public void exigirLocal(long n, Long localId, boolean exigirAlcance) {
        if (localId == null) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Falta el local.");
        }
        Boolean activo = jdbc.sql("SELECT activo FROM local WHERE negocio_id = :n AND id = :id").param("n", n).param("id", localId).query(Boolean.class).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "El local no existe."));
        if (!activo) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El local está desactivado.");
        }
        var ctx = ContextoActual.requerido();
        if (exigirAlcance && !ctx.esDueno() && !ctx.puedeOperarEnLocal(localId)) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO, "No tienes asignado ese local.");
        }
    }

    /** Locales que el usuario puede consultar: nulo si todos (dueño). */
    public java.util.Set<Long> localesVisibles() {
        var ctx = ContextoActual.requerido();
        return ctx.esDueno() ? null : ctx.locales();
    }

    public static void exigirLineas(java.util.List<?> lineas) {
        if (lineas == null || lineas.isEmpty()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Agrega al menos un producto.");
        }
        if (lineas.size() > 200) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Un documento admite hasta 200 líneas.");
        }
    }
}
