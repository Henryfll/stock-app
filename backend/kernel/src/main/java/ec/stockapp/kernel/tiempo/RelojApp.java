package ec.stockapp.kernel.tiempo;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Reglas de tiempo (decisiones 11 y 12): se guarda en UTC y «hoy» es el día calendario de Ecuador continental.
 */
public final class RelojApp {

    public static final ZoneId ZONA_ECUADOR = ZoneId.of("America/Guayaquil");

    private RelojApp() {
    }

    public static Clock utc() {
        return Clock.systemUTC();
    }

    public static Instant ahora(Clock reloj) {
        return reloj.instant();
    }

    /** Día calendario actual en Ecuador continental. */
    public static LocalDate hoy(Clock reloj) {
        return LocalDate.ofInstant(reloj.instant(), ZONA_ECUADOR);
    }

    /** Un lote vence al terminar el día de su caducidad; un lote sin fecha nunca vence (regla 18). */
    public static boolean estaVencido(LocalDate caducidad, Clock reloj) {
        return caducidad != null && caducidad.isBefore(hoy(reloj));
    }
}
