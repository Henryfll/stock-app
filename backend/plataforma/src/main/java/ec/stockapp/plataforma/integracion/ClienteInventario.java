package ec.stockapp.plataforma.integracion;

import java.util.UUID;

/** Paso 3 del alta: el primer local y las categorías sugeridas del tipo de negocio (RF-41), en {@code inventario-ventas}. */
public interface ClienteInventario {

    /** Si este despliegue puede crear el primer local; mientras el servicio no exista, el paso se omite y queda registrado. */
    boolean disponible();

    void crearPrimerLocal(UUID altaId, long negocioId, long tipoNegocioId, String nombreLocal);
}
