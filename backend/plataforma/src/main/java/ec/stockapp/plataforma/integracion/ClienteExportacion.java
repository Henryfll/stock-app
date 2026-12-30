package ec.stockapp.plataforma.integracion;

/** Pide a identidad e inventario su parte de la exportación del negocio: un ZIP de CSV cada una. */
public interface ClienteExportacion {

    /** {@code servicio}: {@code identidad} o {@code inventario}. */
    byte[] parte(String servicio, long negocioId);
}
