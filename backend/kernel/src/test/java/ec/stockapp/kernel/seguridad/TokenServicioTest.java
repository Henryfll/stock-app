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

    @Test
    void cadaOrigenSeVerificaConSuPropiaClave() {
        var parGateway = ClavesToken.generarPar();
        var parPlataforma = ClavesToken.generarPar();
        var verificador = new VerificadorTokenServicio(
                origen -> switch (origen) {
                    case "gateway" -> (java.security.interfaces.ECPublicKey) parGateway.getPublic();
                    case "plataforma" -> (java.security.interfaces.ECPublicKey) parPlataforma.getPublic();
                    default -> null;
                }, java.time.Clock.systemUTC(), "identidad");
        var delGateway = new EmisorTokenServicio("gateway", (java.security.interfaces.ECPrivateKey) parGateway.getPrivate(), java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(1));
        var dePlataforma = new EmisorTokenServicio("plataforma", (java.security.interfaces.ECPrivateKey) parPlataforma.getPrivate(), java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(1));
        var intruso = new EmisorTokenServicio("plataforma", (java.security.interfaces.ECPrivateKey) parGateway.getPrivate(), java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(1));
        var desconocido = new EmisorTokenServicio("inventario", (java.security.interfaces.ECPrivateKey) parPlataforma.getPrivate(), java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(1));

        assertThat(verificador.verificar(delGateway.emitir("identidad", java.util.List.of("*"))).origen()).isEqualTo("gateway");
        assertThat(verificador.verificar(dePlataforma.emitir("identidad", java.util.List.of("alta"))).origen()).isEqualTo("plataforma");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> verificador.verificar(intruso.emitir("identidad", java.util.List.of("alta"))))
                .as("firmar con la clave de otro servicio no suplanta al origen").isInstanceOf(ec.stockapp.kernel.errores.ErrorNegocio.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> verificador.verificar(desconocido.emitir("identidad", java.util.List.of("alta"))))
                .isInstanceOf(ec.stockapp.kernel.errores.ErrorNegocio.class);
    }
}
