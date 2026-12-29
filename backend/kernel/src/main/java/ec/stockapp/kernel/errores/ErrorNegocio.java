package ec.stockapp.kernel.errores;

import java.util.Map;

/**
 * Error esperado de negocio, con un código estable y datos opcionales para el cliente.
 */
public class ErrorNegocio extends RuntimeException {

    private final CodigoError codigo;
    private final Map<String, Object> datos;

    public ErrorNegocio(CodigoError codigo) {
        this(codigo, codigo.mensaje(), Map.of());
    }

    public ErrorNegocio(CodigoError codigo, String detalle) {
        this(codigo, detalle, Map.of());
    }

    public ErrorNegocio(CodigoError codigo, String detalle, Map<String, Object> datos) {
        super(detalle);
        this.codigo = codigo;
        this.datos = Map.copyOf(datos);
    }

    public CodigoError codigo() {
        return codigo;
    }

    public Map<String, Object> datos() {
        return datos;
    }
}
