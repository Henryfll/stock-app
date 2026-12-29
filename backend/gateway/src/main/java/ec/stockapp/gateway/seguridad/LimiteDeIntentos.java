package ec.stockapp.gateway.seguridad;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Limitación de tasa por clave (IP y acción) con ventana fija de un minuto, en memoria de cada instancia.
 * Es una primera barrera; el límite por cuenta lo da el bloqueo de identidad-acceso y, si hace falta repartirlo
 * entre instancias, se cambia por Bucket4j sobre una tienda compartida.
 */
@Component
public class LimiteDeIntentos {

    private record Ventana(long inicioMs, int usados) {
    }

    private final ConcurrentHashMap<String, Ventana> ventanas = new ConcurrentHashMap<>();
    private final Clock reloj;

    public LimiteDeIntentos(Clock reloj) {
        this.reloj = reloj;
    }

    /** Borra los contadores; lo usan las pruebas para aislarse entre sí. */
    public void reiniciar() {
        ventanas.clear();
    }

    /** Devuelve verdadero si la acción cabe en el límite; cuenta el intento. */
    public boolean permitir(String clave, int maximoPorMinuto) {
        long ahora = reloj.millis();
        if (ventanas.size() > 50_000) {
            ventanas.entrySet().removeIf(e -> ahora - e.getValue().inicioMs() > 60_000);
        }
        Ventana v = ventanas.merge(clave, new Ventana(ahora, 1),
                (actual, nueva) -> ahora - actual.inicioMs() >= 60_000 ? nueva : new Ventana(actual.inicioMs(), actual.usados() + 1));
        return v.usados() <= maximoPorMinuto;
    }
}
