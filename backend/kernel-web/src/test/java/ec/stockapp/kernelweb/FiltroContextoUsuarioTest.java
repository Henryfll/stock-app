package ec.stockapp.kernelweb;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.kernel.seguridad.ClavesToken;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EmisorTokenInterno;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import ec.stockapp.kernel.seguridad.VerificadorTokenInterno;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class FiltroContextoUsuarioTest {

    private final KeyPair par = ClavesToken.generarPar();
    private final Clock reloj = Clock.systemUTC();
    private final EmisorTokenInterno emisor =
            new EmisorTokenInterno((ECPrivateKey) par.getPrivate(), reloj, Duration.ofSeconds(45), "gateway");
    private final FiltroContextoUsuario filtro = new FiltroContextoUsuario(
            new VerificadorTokenInterno((ECPublicKey) par.getPublic(), reloj, "gateway"), List.of("/actuator/health"));

    private ContextoUsuario usuario(EstadoNegocio estado) {
        return new ContextoUsuario(7, TipoCuenta.NEGOCIO, 42L, 1L, false, estado, Set.of("VER_STOCK"), Set.of(1L), 3L);
    }

    private MockHttpServletResponse ejecutar(String ruta, String token, AtomicReference<ContextoUsuario> visto) throws Exception {
        MockHttpServletRequest peticion = new MockHttpServletRequest("GET", ruta);
        peticion.setRequestURI(ruta);
        if (token != null) {
            peticion.addHeader(FiltroContextoUsuario.ENCABEZADO, token);
        }
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        filtro.doFilter(peticion, respuesta, new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                visto.set(ContextoActual.actual().orElse(null));
            }
        });
        return respuesta;
    }

    @Test
    void fijaElContextoSoloDuranteLaPeticion() throws Exception {
        AtomicReference<ContextoUsuario> visto = new AtomicReference<>();
        MockHttpServletResponse respuesta = ejecutar("/api/stock", emisor.emitir(usuario(EstadoNegocio.ACTIVO)), visto);

        assertThat(respuesta.getStatus()).isEqualTo(200);
        assertThat(visto.get()).isEqualTo(usuario(EstadoNegocio.ACTIVO));
        assertThat(ContextoActual.actual()).isEmpty();
    }

    @Test
    void sinTokenOTokenFalsoRespondeNoAutenticado() throws Exception {
        AtomicReference<ContextoUsuario> visto = new AtomicReference<>();

        MockHttpServletResponse sinToken = ejecutar("/api/stock", null, visto);
        MockHttpServletResponse falso = ejecutar("/api/stock", "abc.def.ghi", visto);

        assertThat(sinToken.getStatus()).isEqualTo(401);
        assertThat(sinToken.getContentAsString()).contains("NO_AUTENTICADO");
        assertThat(falso.getStatus()).isEqualTo(401);
        assertThat(visto.get()).isNull();
    }

    @Test
    void unNegocioSuspendidoNoPuedeOperarAunqueElTokenSeaValido() throws Exception {
        AtomicReference<ContextoUsuario> visto = new AtomicReference<>();
        MockHttpServletResponse respuesta = ejecutar("/api/stock", emisor.emitir(usuario(EstadoNegocio.SUSPENDIDO)), visto);

        assertThat(respuesta.getStatus()).isEqualTo(403);
        assertThat(respuesta.getContentAsString()).contains("NEGOCIO_SUSPENDIDO");
        assertThat(visto.get()).isNull();
    }

    @Test
    void lasRutasDeSaludNoExigenToken() throws Exception {
        AtomicReference<ContextoUsuario> visto = new AtomicReference<>();
        assertThat(ejecutar("/actuator/health", null, visto).getStatus()).isEqualTo(200);
    }
}
