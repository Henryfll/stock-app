package ec.stockapp.plataforma.integracion;

import java.util.UUID;

/** Hasta que {@code inventario-ventas} ofrezca el alta de locales (hito 5): el paso queda OMITIDO, no HECHO. */
public class SinInventario implements ClienteInventario {

    @Override
    public boolean disponible() {
        return false;
    }

    @Override
    public void crearPrimerLocal(UUID altaId, long negocioId, long tipoNegocioId, String nombreLocal) {
        throw new UnsupportedOperationException("inventario-ventas todavía no está disponible");
    }
}
