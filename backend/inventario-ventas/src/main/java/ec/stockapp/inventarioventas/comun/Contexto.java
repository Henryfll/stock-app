package ec.stockapp.inventarioventas.comun;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.dinero.Dinero;
import java.math.BigDecimal;

/** Atajos para leer el negocio y el usuario de la petición; el negocio solo sale del token interno firmado. */
public final class Contexto {

    private Contexto() {
    }

    public static long negocio() {
        return ContextoActual.negocioIdRequerido();
    }

    public static long actor() {
        return ContextoActual.requerido().cuentaId();
    }

    public static boolean tiene(Permiso permiso) {
        return ContextoActual.requerido().tiene(permiso);
    }

    public static void exigir(Permiso permiso) {
        if (!tiene(permiso)) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO);
        }
    }

    /** Importe con a lo sumo 2 decimales; más decimales se rechazan en lugar de redondearse en silencio. */
    public static BigDecimal importe(BigDecimal valor) {
        return valor == null ? null : Dinero.de(valor.toPlainString()).valor();
    }

    public static String texto(String valor, String campo, int maximo) {
        if (valor == null || valor.isBlank()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, campo + " es obligatorio.");
        }
        String t = valor.trim();
        if (t.length() > maximo) {
            throw new ErrorNegocio(CodigoError.VALIDACION, campo + " admite hasta " + maximo + " caracteres.");
        }
        return t;
    }

    /** Texto opcional: vacío equivale a no informado. */
    public static String opcional(String valor, String campo, int maximo) {
        return valor == null || valor.isBlank() ? null : texto(valor, campo, maximo);
    }
}
