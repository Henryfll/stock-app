package ec.stockapp.kernel.seguridad;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import java.util.Set;

/**
 * Quién hace la petición, con los permisos y locales vigentes que el gateway resolvió en esa petición.
 * Viaja en el token interno firmado y es la única fuente del {@code negocioId} dentro de un servicio.
 *
 * @param negocioId nulo para un administrador de la plataforma
 * @param sesionId  sesión de la petición (nulo en procesos del sistema)
 * @param reautenticadaHasta instante (segundos desde 1970) hasta el cual el administrador confirmó su identidad de nuevo; nulo si no
 * @param permisos  nombres de permisos de rol (negocios) o de administrador
 */
public record ContextoUsuario(
        long cuentaId,
        TipoCuenta tipo,
        Long negocioId,
        Long membresiaId,
        boolean esDueno,
        EstadoNegocio estadoNegocio,
        Set<String> permisos,
        Set<Long> locales,
        Long sesionId,
        Long reautenticadaHasta) {

    public ContextoUsuario {
        permisos = Set.copyOf(permisos);
        locales = Set.copyOf(locales);
    }

    /** Constructor sin reautenticación, para cuentas de negocio. */
    public ContextoUsuario(long cuentaId, TipoCuenta tipo, Long negocioId, Long membresiaId, boolean esDueno,
            EstadoNegocio estadoNegocio, Set<String> permisos, Set<Long> locales, Long sesionId) {
        this(cuentaId, tipo, negocioId, membresiaId, esDueno, estadoNegocio, permisos, locales, sesionId, null);
    }

    /** Si la reautenticación del administrador sigue vigente en el instante dado. */
    public boolean reautenticadoEn(java.time.Instant ahora) {
        return reautenticadaHasta != null && ahora.getEpochSecond() <= reautenticadaHasta;
    }

    /** Contexto para procesos del sistema que actúan sobre un negocio (por ejemplo, la revisión nocturna). */
    public static ContextoUsuario deSistema(long negocioId) {
        return new ContextoUsuario(0, TipoCuenta.NEGOCIO, negocioId, null, false, EstadoNegocio.ACTIVO, Set.of(), Set.of(), null, null);
    }

    public boolean tiene(Permiso permiso) {
        return permisos.contains(permiso.name());
    }

    public boolean tiene(String permiso) {
        return permisos.contains(permiso);
    }

    public boolean puedeOperarEnLocal(long localId) {
        return locales.contains(localId);
    }

    public long negocioIdRequerido() {
        if (negocioId == null) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO, "Esta operación requiere un negocio.");
        }
        return negocioId;
    }
}
