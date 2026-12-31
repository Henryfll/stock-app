package ec.stockapp.kerneldatos.almacen;

/**
 * Almacén de objetos de la plataforma (exportaciones). La implementación de producción es S3 (§9.3 de los requerimientos);
 * mientras no haya credenciales se usa {@link AlmacenLocal}. Las claves las genera el servidor, nunca el cliente.
 */
public interface AlmacenObjetos {

    void guardar(String clave, byte[] contenido);

    /** {@code null} si no existe. */
    byte[] leer(String clave);

    void borrar(String clave);
}
