package ec.stockapp.inventarioventas.stock;

import org.springframework.stereotype.Component;

/**
 * Pregunta única "¿hay stock?" para las reglas que bloquean cierres y eliminaciones (reglas 7 y 16). Hasta que existan
 * el kárdex y los saldos (hito 6) ningún local ni producto puede tener stock, así que siempre responde que no; el
 * hito 6 cambia solo estas dos consultas.
 */
@Component
public class Existencias {

    public boolean hayEnLocal(long negocioId, long localId) {
        return false;
    }

    public boolean hayDeProducto(long negocioId, long productoId) {
        return false;
    }
}
