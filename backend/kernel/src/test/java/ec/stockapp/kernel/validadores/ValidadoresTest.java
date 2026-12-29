package ec.stockapp.kernel.validadores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Los vectores de prueba son números de uso público. Antes del lanzamiento se deben contrastar con
 * el algoritmo oficial del SRI y con RUC reales de prueba.
 */
class ValidadoresTest {

    @Test
    void aceptaUnaCedulaConDigitoVerificadorCorrecto() {
        assertThat(Cedula.esValida("1710034065")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1710034066", "1710034060", "9910034065", "1760034065", "171003406", "17100340651", "abcdefghij", ""})
    void rechazaCedulasInvalidas(String cedula) {
        assertThat(Cedula.esValida(cedula)).isFalse();
    }

    @Test
    void rechazaCedulaNula() {
        assertThat(Cedula.esValida(null)).isFalse();
    }

    @Test
    void aceptaUnRucDePersonaNatural() {
        assertThat(Ruc.tipo("1710034065001")).isEqualTo(Ruc.Tipo.PERSONA_NATURAL);
        assertThat(Ruc.esValido("1710034065001")).isTrue();
    }

    @Test
    void aceptaUnRucDeSociedadPrivada() {
        assertThat(Ruc.tipo("1790016919001")).isEqualTo(Ruc.Tipo.SOCIEDAD_PRIVADA);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "1710034065002",  // no termina en 001
        "1710034066001",  // cédula con verificador incorrecto
        "1790016918001",  // sociedad con verificador incorrecto
        "1760016919001",  // tercer dígito 6 (entidad pública): no se acepta en el MVP
        "171003406500",   // 12 dígitos
        "17100340650011", // 14 dígitos
        "9910034065001",  // provincia inexistente
        "17AB034065001"
    })
    void rechazaRucInvalidos(String ruc) {
        assertThat(Ruc.esValido(ruc)).isFalse();
    }

    @Test
    void validarLanzaElCodigoDeErrorEstable() {
        assertThatThrownBy(() -> Ruc.validar("123"))
                .isInstanceOfSatisfying(ErrorNegocio.class, e -> assertThat(e.codigo()).isEqualTo(CodigoError.RUC_INVALIDO));
        Ruc.validar("1710034065001");
    }
}
