package ec.stockapp.kernel.seguridad;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.util.Optional;

/**
 * Contexto de la petición en curso, ligado al hilo. Lo fija el filtro de cada servicio a partir del token interno
 * y se limpia al terminar; los procesos del sistema lo fijan explícitamente con {@link #usar(ContextoUsuario)}.
 */
public final class ContextoActual {

    private static final ThreadLocal<ContextoUsuario> ACTUAL = new ThreadLocal<>();

    private ContextoActual() {
    }

    /** Fija el contexto hasta cerrar el alcance devuelto, y luego restaura el anterior. */
    public static Alcance usar(ContextoUsuario contexto) {
        ContextoUsuario anterior = ACTUAL.get();
        ACTUAL.set(contexto);
        return new Alcance(anterior);
    }

    public static Optional<ContextoUsuario> actual() {
        return Optional.ofNullable(ACTUAL.get());
    }

    public static ContextoUsuario requerido() {
        ContextoUsuario contexto = ACTUAL.get();
        if (contexto == null) {
            throw new ErrorNegocio(CodigoError.NO_AUTENTICADO);
        }
        return contexto;
    }

    public static long negocioIdRequerido() {
        return requerido().negocioIdRequerido();
    }

    public static final class Alcance implements AutoCloseable {

        private final ContextoUsuario anterior;

        private Alcance(ContextoUsuario anterior) {
            this.anterior = anterior;
        }

        @Override
        public void close() {
            if (anterior == null) {
                ACTUAL.remove();
            } else {
                ACTUAL.set(anterior);
            }
        }
    }
}
