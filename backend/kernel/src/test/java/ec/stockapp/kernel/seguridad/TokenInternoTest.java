package ec.stockapp.kernel.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TokenInternoTest {

    private static final Instant T0 = Instant.parse("2027-02-01T15:00:00Z");
    private final KeyPair par = ClavesToken.generarPar();
    private final EmisorTokenInterno emisor = new EmisorTokenInterno(
            (ECPrivateKey) par.getPrivate(), Clock.fixed(T0, ZoneOffset.UTC), Duration.ofSeconds(45), "gateway");

    private VerificadorTokenInterno verificadorEn(Instant ahora) {
        return new VerificadorTokenInterno((ECPublicKey) par.getPublic(), Clock.fixed(ahora, ZoneOffset.UTC), "gateway");
    }

    private static ContextoUsuario vendedor() {
        return new ContextoUsuario(7, TipoCuenta.NEGOCIO, 42L, 99L, false, EstadoNegocio.ACTIVO,
                Set.of("REGISTRAR_VENTAS", "VER_STOCK"), Set.of(1L, 2L), 11L);
    }

    @Test
    void elContextoViajaIntactoEntreElGatewayYUnServicio() {
        String token = emisor.emitir(vendedor());

        ContextoUsuario contexto = verificadorEn(T0.plusSeconds(10)).verificar(token);

        assertThat(contexto).isEqualTo(vendedor());
        assertThat(contexto.tiene(ec.stockapp.kernel.permisos.Permiso.REGISTRAR_VENTAS)).isTrue();
        assertThat(contexto.tiene(ec.stockapp.kernel.permisos.Permiso.ANULAR_VENTAS)).isFalse();
        assertThat(contexto.puedeOperarEnLocal(2)).isTrue();
        assertThat(contexto.puedeOperarEnLocal(3)).isFalse();
    }

    @Test
    void unAdministradorNoTieneNegocio() {
        ContextoUsuario admin = new ContextoUsuario(1, TipoCuenta.ADMINISTRADOR, null, null, false, null,
                Set.of("ALTA_NEGOCIOS"), Set.of(), null);

        ContextoUsuario leido = verificadorEn(T0).verificar(emisor.emitir(admin));

        assertThat(leido.negocioId()).isNull();
        assertThat(leido.tipo()).isEqualTo(TipoCuenta.ADMINISTRADOR);
        assertThatThrownBy(leido::negocioIdRequerido).isInstanceOf(ErrorNegocio.class);
    }

    @Test
    void rechazaUnTokenVencido() {
        String token = emisor.emitir(vendedor());

        assertThatThrownBy(() -> verificadorEn(T0.plusSeconds(60)).verificar(token))
                .isInstanceOfSatisfying(ErrorNegocio.class, e -> assertThat(e.codigo()).isEqualTo(CodigoError.NO_AUTENTICADO));
    }

    @Test
    void rechazaUnTokenFirmadoPorOtraClave() {
        KeyPair otro = ClavesToken.generarPar();
        EmisorTokenInterno falso = new EmisorTokenInterno(
                (ECPrivateKey) otro.getPrivate(), Clock.fixed(T0, ZoneOffset.UTC), Duration.ofSeconds(45), "gateway");

        assertThatThrownBy(() -> verificadorEn(T0).verificar(falso.emitir(vendedor())))
                .isInstanceOf(ErrorNegocio.class);
    }

    @Test
    void rechazaUnTokenAlteradoYElEmisorIncorrecto() {
        String token = emisor.emitir(vendedor());
        String[] partes = token.split("\\.");
        String alterado = partes[0] + "." + partes[1].substring(0, partes[1].length() - 2) + "AA" + "." + partes[2];

        assertThatThrownBy(() -> verificadorEn(T0).verificar(alterado)).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> new VerificadorTokenInterno((ECPublicKey) par.getPublic(),
                Clock.fixed(T0, ZoneOffset.UTC), "otro-emisor").verificar(token)).isInstanceOf(ErrorNegocio.class);
        assertThatThrownBy(() -> verificadorEn(T0).verificar("no-es-un-token")).isInstanceOf(ErrorNegocio.class);
    }

    @Test
    void lasClavesSeIntercambianComoPem() {
        String pemPublica = ClavesToken.publicaAPem((ECPublicKey) par.getPublic());
        String pemPrivada = ClavesToken.privadaAPem((ECPrivateKey) par.getPrivate());

        EmisorTokenInterno desdePem = new EmisorTokenInterno(
                ClavesToken.leerPrivada(pemPrivada), Clock.fixed(T0, ZoneOffset.UTC), Duration.ofSeconds(45), "gateway");
        VerificadorTokenInterno verificador = new VerificadorTokenInterno(
                ClavesToken.leerPublica(pemPublica), Clock.fixed(T0, ZoneOffset.UTC), "gateway");

        assertThat(verificador.verificar(desdePem.emitir(vendedor()))).isEqualTo(vendedor());
    }

    @Test
    void elContextoActualSeRestauraAlCerrarElAlcance() {
        assertThat(ContextoActual.actual()).isEmpty();
        try (var ignorado = ContextoActual.usar(vendedor())) {
            assertThat(ContextoActual.negocioIdRequerido()).isEqualTo(42L);
            try (var interno = ContextoActual.usar(ContextoUsuario.deSistema(5))) {
                assertThat(ContextoActual.negocioIdRequerido()).isEqualTo(5L);
            }
            assertThat(ContextoActual.negocioIdRequerido()).isEqualTo(42L);
        }
        assertThat(ContextoActual.actual()).isEmpty();
        assertThatThrownBy(ContextoActual::requerido).isInstanceOf(ErrorNegocio.class);
    }

    @Test
    void laReautenticacionDelAdministradorViajaYCaduca() {
        long hasta = T0.plusSeconds(300).getEpochSecond();
        ContextoUsuario admin = new ContextoUsuario(1, TipoCuenta.ADMINISTRADOR, null, null, false, null, Set.of(), Set.of(), 2L, hasta);

        ContextoUsuario leido = verificadorEn(T0).verificar(emisor.emitir(admin));

        assertThat(leido.reautenticadaHasta()).isEqualTo(hasta);
        assertThat(leido.reautenticadoEn(T0.plusSeconds(299))).isTrue();
        assertThat(leido.reautenticadoEn(T0.plusSeconds(301))).isFalse();
        assertThat(vendedor().reautenticadoEn(T0)).isFalse();
    }
}
