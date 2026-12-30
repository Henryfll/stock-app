package ec.stockapp.plataforma.integracion;

import java.util.List;
import java.util.UUID;

/** Hasta que {@code inventario-ventas} ofrezca el alta de locales : el paso queda OMITIDO, no HECHO. */
public class SinInventario implements ClienteInventario {

    @Override
    public boolean disponible() {
        return false;
    }

    @Override
    public void crearPrimerLocal(UUID altaId, long negocioId, String nombreLocal, boolean controlaLotes, List<String> categorias) {
        throw new UnsupportedOperationException("inventario-ventas todavía no está disponible");
    }

    @Override
    public ImpactoTarifa impactoDeTarifa(long tarifaId) {
        throw new ec.stockapp.kernel.errores.ErrorNegocio(ec.stockapp.kernel.errores.CodigoError.SERVICIO_NO_DISPONIBLE);
    }
}
