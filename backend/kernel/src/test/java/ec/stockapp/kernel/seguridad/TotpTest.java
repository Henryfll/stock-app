package ec.stockapp.kernel.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TotpTest {

    // Vectores de la RFC 6238 (apéndice B), secreto ASCII "12345678901234567890", SHA-1, ocho dígitos truncados a seis
    private static final byte[] SECRETO_RFC = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @Test
    void coincideConLosVectoresDeLaRfc6238() {
        assertThat(Totp.codigo(SECRETO_RFC, Totp.paso(Instant.ofEpochSecond(59)))).isEqualTo("287082");
        assertThat(Totp.codigo(SECRETO_RFC, Totp.paso(Instant.ofEpochSecond(1111111109L)))).isEqualTo("081804");
        assertThat(Totp.codigo(SECRETO_RFC, Totp.paso(Instant.ofEpochSecond(1111111111L)))).isEqualTo("050471");
        assertThat(Totp.codigo(SECRETO_RFC, Totp.paso(Instant.ofEpochSecond(1234567890L)))).isEqualTo("005924");
        assertThat(Totp.codigo(SECRETO_RFC, Totp.paso(Instant.ofEpochSecond(2000000000L)))).isEqualTo("279037");
    }

    @Test
    void aceptaLaVentanaDeUnPasoYRechazaLoDemas() {
        byte[] s = Totp.generarSecreto();
        Instant t = Instant.parse("2027-03-01T10:00:10Z");
        long paso = Totp.paso(t);
        assertThat(Totp.verificar(s, Totp.codigo(s, paso), t, -1)).isEqualTo(paso);
        assertThat(Totp.verificar(s, Totp.codigo(s, paso - 1), t, -1)).isEqualTo(paso - 1);
        assertThat(Totp.verificar(s, Totp.codigo(s, paso + 1), t, -1)).isEqualTo(paso + 1);
        assertThat(Totp.verificar(s, Totp.codigo(s, paso - 2), t, -1)).isEqualTo(-1);
        assertThat(Totp.verificar(s, Totp.codigo(s, paso + 2), t, -1)).isEqualTo(-1);
    }

    @Test
    void unCodigoYaUsadoNoSirveOtraVez() {
        byte[] s = Totp.generarSecreto();
        Instant t = Instant.parse("2027-03-01T10:00:10Z");
        long usado = Totp.verificar(s, Totp.codigo(s, Totp.paso(t)), t, -1);
        assertThat(usado).isPositive();
        assertThat(Totp.verificar(s, Totp.codigo(s, Totp.paso(t)), t, usado)).isEqualTo(-1);
        assertThat(Totp.verificar(s, Totp.codigo(s, usado - 1), t, usado)).isEqualTo(-1);
    }

    @Test
    void rechazaCodigosMalFormados() {
        byte[] s = Totp.generarSecreto();
        for (String malo : new String[] {null, "", "12345", "1234567", "abcdef", "12 345"}) {
            assertThat(Totp.verificar(s, malo, Instant.now(), -1)).isEqualTo(-1);
        }
    }

    @Test
    void base32IdaYVuelta() {
        byte[] s = Totp.generarSecreto();
        assertThat(Totp.deBase32(Totp.aBase32(s))).isEqualTo(s);
        assertThat(Totp.aBase32("12345678901234567890".getBytes(StandardCharsets.US_ASCII))).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assertThatThrownBy(() -> Totp.deBase32("1!")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void laUriDeAprovisionamientoLaLeenLasAplicaciones() {
        String uri = Totp.uriDeAprovisionamiento("StockApp", "admin@stockapp.ec", SECRETO_RFC);
        assertThat(uri).startsWith("otpauth://totp/StockApp%3Aadmin%40stockapp.ec?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ")
                .contains("issuer=StockApp").contains("digits=6").contains("period=30");
    }

    @Test
    void cifraYDescifraSecretosYElContextoCuenta() {
        var cifrado = new CifradoSecretos(CifradoSecretos.generarClave());
        byte[] secreto = Totp.generarSecreto();
        String guardado = cifrado.cifrar(secreto, "cuenta:7");
        assertThat(guardado).doesNotContain(Totp.aBase32(secreto));
        assertThat(cifrado.descifrar(guardado, "cuenta:7")).isEqualTo(secreto);
        assertThat(cifrado.cifrar(secreto, "cuenta:7")).as("IV nuevo en cada cifrado").isNotEqualTo(guardado);
        assertThatThrownBy(() -> cifrado.descifrar(guardado, "cuenta:8")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CifradoSecretos(CifradoSecretos.generarClave()).descifrar(guardado, "cuenta:7"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
