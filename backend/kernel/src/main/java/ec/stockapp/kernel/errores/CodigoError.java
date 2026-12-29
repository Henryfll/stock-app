package ec.stockapp.kernel.errores;

/**
 * Códigos de error estables del API. Los clientes deciden su comportamiento por el código, no por el texto.
 */
public enum CodigoError {
    CREDENCIALES_INVALIDAS(401, "Correo o contraseña incorrectos."),
    CUENTA_BLOQUEADA(423, "Demasiados intentos. Intenta de nuevo en 15 minutos."),
    CLAVE_TEMPORAL_VENCIDA(401, "La contraseña temporal venció. Pide una nueva a tu dueño."),
    ENLACE_INVALIDO(400, "El enlace no es válido o ya venció."),
    NO_AUTENTICADO(401, "Tu sesión terminó. Ingresa de nuevo."),
    REAUTENTICACION_REQUERIDA(401, "Confirma tu identidad para continuar."),
    PERMISO_DENEGADO(403, "No tienes permiso para hacer esto."),
    NEGOCIO_SUSPENDIDO(403, "Negocio suspendido o dado de baja: comunícate con el administrador."),
    TERMINOS_PENDIENTES(403, "Debes aceptar los términos y condiciones para continuar."),
    CAMBIO_CONTRASENA_REQUERIDO(403, "Debes cambiar tu contraseña antes de continuar."),
    NO_ENCONTRADO(404, "No encontramos lo que buscas."),
    VALIDACION(400, "Hay datos que debes corregir."),
    VALOR_INVALIDO(400, "El valor no es válido."),
    RUC_INVALIDO(422, "El RUC no es válido."),
    STOCK_INSUFICIENTE(409, "No hay stock suficiente."),
    RUC_YA_EXISTE(409, "Ya existe un negocio con ese RUC."),
    CORREO_YA_EXISTE(409, "Ese correo ya está en uso."),
    PRECIO_BAJO_COSTO(409, "Hay productos con un precio menor que su costo. Confirma para continuar."),
    CODIGO_DUPLICADO(409, "Ese código ya está en uso."),
    PERMISO_RESERVADO(422, "Ese permiso solo lo tiene el Dueño."),
    ULTIMO_DUENO(409, "El negocio debe conservar al menos un dueño."),
    CONFLICTO(409, "La operación entra en conflicto con el estado actual."),
    DEMASIADAS_PETICIONES(429, "Demasiados intentos. Espera un minuto e inténtalo de nuevo."),
    CLIENTE_DESACTUALIZADO(426, "Hay una versión nueva de la app. Recarga para continuar."),
    SERVICIO_NO_DISPONIBLE(503, "El servicio no está disponible. Intenta de nuevo en un momento."),
    ERROR_INTERNO(500, "Ocurrió un error inesperado.");

    private final int estadoHttp;
    private final String mensaje;

    CodigoError(int estadoHttp, String mensaje) {
        this.estadoHttp = estadoHttp;
        this.mensaje = mensaje;
    }

    public int estadoHttp() {
        return estadoHttp;
    }

    public String mensaje() {
        return mensaje;
    }
}
