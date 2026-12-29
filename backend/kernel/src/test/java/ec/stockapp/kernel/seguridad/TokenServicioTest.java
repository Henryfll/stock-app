package ec.stockapp.kernel.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.kernel.errores.ErrorNegocio;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class TokenServicioTest {

    private static final Instant T0 = Instant.parse("2027-02-01T15:00:00Z");
    private final KeyPair par = ClavesToken.generarPar();
    private final EmisorTokenServicio emisor = new EmisorTokenServicio("gateway", (ECPrivateKey) par.getPrivate(),
            Clock.fixed(T0, ZoneOffset.UTC), Duration.ofMinutes(2));

    private VerificadorTokenServicio verificador(String audiencia, Instant ahora) {
        return new VerificadorTokenServicio((ECPublicKey) par.getPublic(), Clock.fixed(ahora, ZoneOffset.UTC), audiencia);
    }

    @Test
    void aceptaUnTokenParaSuAudienciaConSusOperaciones() {
        var llamada = verificador("identidad", T0).verificar(emisor.emitir("identidad", List.of("introspeccion")));
        assertThat(llamada.origen()).isEqualTo("gateway");
        assertThat(llamada.permite("introspeccion")).isTrue();
        assertThat(llamada.permite("login")).isFalse();
    }

    @Test
    void rechazaOtraAudienciaVencidoYElTokenDeUsuario() {
        String token = emisor.emitir("identidad", List.of("*"));
        assertThatThrownBy(() -> verificador("plataforma", T0).verificar(token)).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> verificador("identidad", T0.plusSeconds(300)).verificar(token)).isInstanceOf(ErrorNegocio.class);

        var usuario = new EmisorTokenInterno((ECPrivateKey) par.getPrivate(), Clock.fixed(T0, ZoneOffset.UTC),
                Duration.ofSeconds(45), "gateway");
        String deUsuario = usuario.emitir(ContextoUsuario.deSistema(1));
        assertThatThrownBy(() -> verificador("identidad", T0).verificar(deUsuario)).isInstanceOf(ErrorNegocio.class);
    }

    @Test
    void elTokenDeServicioNoSirveComoTokenDeUsuario() {
        String token = emisor.emitir("identidad", List.of("*"));
        var usuario = new VerificadorTokenInterno((ECPublicKey) par.getPublic(), Clock.fixed(T0, ZoneOffset.UTC), "gateway");
        assertThatThrownBy(() -> usuario.verificar(token)).isInstanceOf(ErrorNegocio.class);
    }
}
