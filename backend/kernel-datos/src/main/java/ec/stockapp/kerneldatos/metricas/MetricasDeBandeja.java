package ec.stockapp.kerneldatos.metricas;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.sql.Timestamp;
import java.time.Clock;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Salud de la bandeja de salida de cada servicio: cuántos eventos esperan y desde hace cuánto el más viejo. Una antigüedad que
 * crece es la señal de que el bus o el destino están caídos (RNF-08); es la alerta que el panel de control debe vigilar.
 */
public class MetricasDeBandeja implements MeterBinder {

    private final JdbcClient jdbc;
    private final Clock reloj;

    public MetricasDeBandeja(JdbcClient jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    @Override
    public void bindTo(MeterRegistry registro) {
        Gauge.builder("stockapp.bandeja.pendientes", this, MetricasDeBandeja::pendientes).description("Eventos de la bandeja de salida sin publicar").register(registro);
        Gauge.builder("stockapp.bandeja.antiguedad", this, MetricasDeBandeja::antiguedad).baseUnit("seconds")
                .description("Antigüedad del evento sin publicar más viejo").register(registro);
        Gauge.builder("stockapp.bandeja.con_error", this, MetricasDeBandeja::conError).description("Eventos sin publicar con al menos un intento fallido").register(registro);
    }

    double pendientes() {
        return consulta("SELECT count(*) FROM evento_salida WHERE publicado_en IS NULL");
    }

    double conError() {
        return consulta("SELECT count(*) FROM evento_salida WHERE publicado_en IS NULL AND intentos > 0");
    }

    double antiguedad() {
        try {
            Timestamp t = jdbc.sql("SELECT min(creado_en) FROM evento_salida WHERE publicado_en IS NULL").query(Timestamp.class).optional().orElse(null);
            return t == null ? 0 : Math.max(0, (reloj.millis() - t.getTime()) / 1000.0);
        } catch (RuntimeException e) {
            return Double.NaN; // la base no responde: el gauge queda sin dato en vez de mentir con un cero
        }
    }

    private double consulta(String sql) {
        try {
            return jdbc.sql(sql).query(Long.class).single();
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }
}
