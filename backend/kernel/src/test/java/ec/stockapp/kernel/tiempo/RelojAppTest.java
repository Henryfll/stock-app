package ec.stockapp.kernel.tiempo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RelojAppTest {

    private static Clock en(String instante) {
        return Clock.fixed(Instant.parse(instante), ZoneOffset.UTC);
    }

    @Test
    void hoyEsElDiaCalendarioDeEcuador() {
        // 02:30 UTC del 10 de enero es todavía el 9 de enero a las 21:30 en Ecuador (UTC-5)
        assertThat(RelojApp.hoy(en("2027-01-10T02:30:00Z"))).isEqualTo(LocalDate.of(2027, 1, 9));
        assertThat(RelojApp.hoy(en("2027-01-10T05:00:00Z"))).isEqualTo(LocalDate.of(2027, 1, 10));
    }

    @Test
    void unLoteVenceAlTerminarElDiaDeSuCaducidad() {
        LocalDate caducidad = LocalDate.of(2027, 1, 9);
        assertThat(RelojApp.estaVencido(caducidad, en("2027-01-10T02:30:00Z"))).isFalse();
        assertThat(RelojApp.estaVencido(caducidad, en("2027-01-10T05:00:00Z"))).isTrue();
    }

    @Test
    void unLoteSinFechaNuncaVence() {
        assertThat(RelojApp.estaVencido(null, en("2099-01-01T00:00:00Z"))).isFalse();
    }
}
