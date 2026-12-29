package ec.stockapp.kerneldatos.consumo;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Garantiza que un consumidor aplique cada evento una sola vez aunque el bus lo entregue varias. El registro
 * del evento y el efecto del consumidor ocurren en la misma transacción: si el efecto falla, el evento no queda
 * marcado y se reintenta.
 */
public class ConsumidorIdempotente {

    private final JdbcClient jdbc;

    public ConsumidorIdempotente(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Ejecuta {@code efecto} solo si es la primera vez que {@code consumidor} ve {@code eventoId}. */
    @Transactional(propagation = Propagation.REQUIRED)
    public boolean procesar(String consumidor, UUID eventoId, Runnable efecto) {
        int nuevos = jdbc.sql("""
                INSERT INTO evento_procesado (consumidor, evento_id) VALUES (:consumidor, :evento)
                ON CONFLICT DO NOTHING
                """)
                .param("consumidor", consumidor)
                .param("evento", eventoId)
                .update();
        if (nuevos == 0) {
            return false;
        }
        efecto.run();
        return true;
    }
}
