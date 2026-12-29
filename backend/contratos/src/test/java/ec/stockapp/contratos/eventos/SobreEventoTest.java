package ec.stockapp.contratos.eventos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class SobreEventoTest {

    @Test
    void cadaEventoNuevoTieneUnIdentificadorPropio() {
        SobreEvento a = SobreEvento.nuevo(TiposEvento.LOCAL_CREADO, 1L, Instant.now(), 1, "{}");
        SobreEvento b = SobreEvento.nuevo(TiposEvento.LOCAL_CREADO, 1L, Instant.now(), 1, "{}");
        assertThat(a.id()).isNotEqualTo(b.id());
        assertThat(a.versionEsquema()).isEqualTo(1);
    }

    @Test
    void exigeLosCamposObligatorios() {
        assertThatThrownBy(() -> SobreEvento.nuevo(null, 1L, Instant.now(), 1, "{}")).isInstanceOf(NullPointerException.class);
    }

    @Test
    void losTiposDeEventoNoSeRepiten() {
        assertThat(TiposEvento.TODOS).doesNotHaveDuplicates();
    }
}
