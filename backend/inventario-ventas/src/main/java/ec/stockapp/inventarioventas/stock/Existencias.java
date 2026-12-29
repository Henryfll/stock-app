package ec.stockapp.inventarioventas.stock;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Pregunta única "¿hay stock?" para las reglas que bloquean cierres y eliminaciones (reglas 7 y 16). */
@Component
public class Existencias {

    private final JdbcClient jdbc;

    public Existencias(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean hayEnLocal(long negocioId, long localId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM saldo WHERE negocio_id = :n AND local_id = :l AND cantidad > 0)").param("n", negocioId).param("l", localId)
                .query(Boolean.class).single();
    }

    public boolean hayDeProducto(long negocioId, long productoId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM saldo WHERE negocio_id = :n AND producto_id = :p AND cantidad > 0)").param("n", negocioId).param("p", productoId)
                .query(Boolean.class).single();
    }
}
