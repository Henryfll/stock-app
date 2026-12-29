package ec.stockapp.kernel.seguridad;

public enum EstadoNegocio {
    ALTA_PENDIENTE,
    ACTIVO,
    SUSPENDIDO,
    DADO_DE_BAJA,
    ALTA_FALLIDA;

    public boolean permiteOperar() {
        return this == ACTIVO;
    }
}
