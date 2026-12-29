package ec.stockapp.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.kernel.seguridad.ClavesToken;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import ec.stockapp.kernel.seguridad.VerificadorTokenInterno;
import ec.stockapp.kernel.seguridad.VerificadorTokenServicio;
import java.io.IOException;
import java.security.KeyPair;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "stockapp.gateway.perfil=ADMIN",
        "stockapp.gateway.prefijo-api=/admin/api/",
        "stockapp.gateway.cookie-segura=true",
        "stockapp.gateway.origenes-permitidos=https://panel.stockapp.ec"})
@org.springframework.test.context.ActiveProfiles("admin")
class GatewayAdminIT {

    static final KeyPair PAR = ClavesToken.generarPar();
    static IdentidadFalsa identidad;
    static IdentidadFalsa plataforma;

    static {
        try {
            identidad = new IdentidadFalsa(new VerificadorTokenServicio((ECPublicKey) PAR.getPublic(), Clock.systemUTC(), "identidad"));
            plataforma = new IdentidadFalsa(new VerificadorTokenServicio((ECPublicKey) PAR.getPublic(), Clock.systemUTC(), "identidad"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("stockapp.gateway.identidad-url", identidad::url);
        r.add("IDENTIDAD_URL", identidad::url);
        r.add("PLATAFORMA_URL", plataforma::url);
        r.add("stockapp.gateway.clave-privada", () -> ClavesToken.privadaAPem((java.security.interfaces.ECPrivateKey) PAR.getPrivate()));
    }

    @AfterAll
    static void cerrar() {
        identidad.close();
        plataforma.close();
    }

    @Value("${local.server.port}") int puerto;
    @org.springframework.beans.factory.annotation.Autowired ec.stockapp.gateway.seguridad.LimiteDeIntentos limite;
    WebTestClient web;

    @BeforeEach
    void preparar() {
        limite.reiniciar();
        identidad.ultimoTokenInterno = null;
        plataforma.ultimoTokenInterno = null;
        identidad.llamadas.clear();
        web = WebTestClient.bindToServer().baseUrl("http://localhost:" + puerto).build();
    }

    private WebTestClient.RequestHeadersSpec<?> post(String ruta, String sesion, Object cuerpo) {
        var spec = web.post().uri(ruta).header("X-App-Requested-By", "stockapp").contentType(MediaType.APPLICATION_JSON);
        if (sesion != null) {
            spec = spec.cookie("asid", sesion);
        }
        return cuerpo == null ? spec : spec.bodyValue(cuerpo);
    }

    @Test
    void elAdministradorIngresaConContrasenaYCodigoYLaCookieEsAsid() {
        var r = post("/admin/api/v1/auth/login", null, Map.of("correo", "admin@stockapp.ec", "clave", "bien", "codigo", "123456")).exchange();
        r.expectStatus().isOk();
        assertThat(r.returnResult(String.class).getResponseHeaders().getFirst("Set-Cookie")).startsWith("asid=tok-admin").contains("HttpOnly");
        post("/admin/api/v1/auth/login", null, Map.of("correo", "admin@stockapp.ec", "clave", "bien")).exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void reautenticarDevuelveHastaCuandoYSuFalloEsUnaCredencialInvalida() {
        post("/admin/api/v1/auth/reautenticar", "tok-admin", Map.of("clave", "bien", "codigo", "123456")).exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.reautenticadaHasta").isNumber();
        post("/admin/api/v1/auth/reautenticar", "tok-admin", Map.of("clave", "bien", "codigo", "000000")).exchange()
                .expectStatus().isUnauthorized().expectBody().jsonPath("$.code").isEqualTo("CREDENCIALES_INVALIDAS");
        post("/admin/api/v1/auth/reautenticar", null, Map.of("clave", "bien", "codigo", "123456")).exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void laReautenticacionVigenteViajaEnElTokenInternoYLasRutasVanAlServicioCorrecto() throws Exception {
        web.get().uri("/admin/api/v1/negocios").cookie("asid", "tok-admin-rea").exchange().expectStatus().isOk();
        var verificador = new VerificadorTokenInterno((ECPublicKey) PAR.getPublic(), Clock.systemUTC(), "gateway");
        ContextoUsuario contexto = verificador.verificar(plataforma.ultimoTokenInterno);
        assertThat(contexto.tipo()).isEqualTo(TipoCuenta.ADMINISTRADOR);
        assertThat(contexto.reautenticadoEn(java.time.Instant.now())).isTrue();
        assertThat(identidad.ultimoTokenInterno).as("los negocios no pasan por identidad").isNull();

        web.get().uri("/admin/api/v1/administradores").cookie("asid", "tok-admin").exchange().expectStatus().isOk();
        assertThat(verificador.verificar(identidad.ultimoTokenInterno).reautenticadoEn(java.time.Instant.now())).isFalse();
    }

    @Test
    void laCookieDeLaPwaNoSirveEnElPanel() {
        web.get().uri("/admin/api/v1/negocios").cookie("sid", "tok-ok").exchange().expectStatus().isUnauthorized();
        web.get().uri("/admin/api/v1/negocios").cookie("asid", "tok-ok").exchange().expectStatus().isUnauthorized();
    }
}
