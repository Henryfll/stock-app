package ec.stockapp.plataforma.integracion;

import java.util.List;
import java.util.UUID;

/** Paso 3 del alta: el primer local y las categorías sugeridas del tipo de negocio (RF-41), en {@code inventario-ventas}. */
public interface ClienteInventario {

    /** Si este despliegue puede crear el primer local; si no está configurado, el paso se omite y queda registrado. */
    boolean disponible();

    /** Idempotente por {@code altaId}: repetir la llamada no crea otro local ni otras categorías. */
    void crearPrimerLocal(UUID altaId, long negocioId, String nombreLocal, boolean controlaLotes, List<String> categorias);

    record ImpactoTarifa(long productos, long negocios, java.util.List<Long> negocioIds) {
    }

    /** Productos y negocios que usan la tarifa; lanza SERVICIO_NO_DISPONIBLE si inventario no responde. */
    ImpactoTarifa impactoDeTarifa(long tarifaId);
}
