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
        "stockapp.gateway.cookie-segura=true",
        "stockapp.gateway.version-minima=2.0.0",
        "stockapp.gateway.origenes-permitidos=https://app.stockapp.ec"})
class GatewayIT {

    static final KeyPair PAR = ClavesToken.generarPar();
    static IdentidadFalsa identidad;

    static {
        try {
            identidad = new IdentidadFalsa(new VerificadorTokenServicio(
                    (ECPublicKey) PAR.getPublic(), Clock.systemUTC(), "identidad"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("stockapp.gateway.identidad-url", identidad::url);
        r.add("IDENTIDAD_URL", identidad::url);
        r.add("stockapp.gateway.clave-privada", () -> ClavesToken.privadaAPem((java.security.interfaces.ECPrivateKey) PAR.getPrivate()));
    }

    @AfterAll
    static void cerrar() {
        identidad.close();
    }

    @Value("${local.server.port}") int puerto;
    @org.springframework.beans.factory.annotation.Autowired ec.stockapp.gateway.seguridad.LimiteDeIntentos limite;
    WebTestClient web;

    @BeforeEach
    void preparar() {
        limite.reiniciar();
        identidad.ultimoTokenInterno = null;
        identidad.llamadas.clear();
        identidad.tokensCerrados.clear();
        web = WebTestClient.bindToServer().baseUrl("http://localhost:" + puerto).build();
    }

    private WebTestClient.RequestHeadersSpec<?> get(String ruta, String sesion) {
        var spec = web.get().uri(ruta).header("X-App-Version", "2.1.0");
        return sesion == null ? spec : spec.cookie("sid", sesion);
    }

    private WebTestClient.RequestHeadersSpec<?> post(String ruta, String sesion, Object cuerpo) {
        var spec = web.post().uri(ruta).header("X-App-Version", "2.1.0").header("X-App-Requested-By", "stockapp")
                .contentType(MediaType.APPLICATION_JSON);
        if (sesion != null) {
            spec = spec.cookie("sid", sesion);
        }
        return cuerpo == null ? spec : spec.bodyValue(cuerpo);
    }

    // ---------- Ingreso ----------

    /** El contrato de autenticación está escrito a mano: cada ruta suya debe existir de verdad en el gateway (y con ese método). */
    @Test
    void elContratoDeAutenticacionDescribeRutasQueExisten() throws Exception {
        var spec = new tools.jackson.databind.json.JsonMapper().readTree(java.nio.file.Path.of("..", "contratos", "openapi", "gateway-auth.json").toFile());
        spec.get("paths").properties().forEach(e -> {
            String ruta = e.getKey();
            if (ruta.startsWith("/admin/")) {
                return; // solo existen con el perfil del panel (GatewayAdminIT)
            }
            e.getValue().properties().forEach(m -> {
                var resp = "get".equals(m.getKey()) ? get(ruta, null) : post(ruta, null, java.util.Map.of());
                int estado = resp.exchange().returnResult(String.class).getStatus().value();
                assertThat(estado).as(m.getKey() + " " + ruta).isNotIn(404, 405);
            });
        });
    }

    @Test
    void elIngresoPoneUnaCookieHttpOnlySeguraYNoDevuelveElToken() {
        var r = post("/api/v1/auth/login", null, Map.of("correo", "ana@tienda.ec", "clave", "bien")).exchange();
        r.expectStatus().isOk();
        r.expectBody().jsonPath("$.token").doesNotExist().jsonPath("$.claveTemporal").isEqualTo(false);
        String cookie = r.returnResult(String.class).getResponseHeaders().getFirst("Set-Cookie");
        assertThat(cookie).startsWith("sid=tok-ok").contains("HttpOnly").contains("Secure").contains("SameSite=Lax").contains("Path=/");
    }

    @Test
    void losErroresDeIngresoLlevanElCodigoDeIdentidad() {
        post("/api/v1/auth/login", null, Map.of("correo", "ana@tienda.ec", "clave", "mal")).exchange()
                .expectStatus().isUnauthorized().expectBody().jsonPath("$.code").isEqualTo("CREDENCIALES_INVALIDAS");
        post("/api/v1/auth/login", null, Map.of("correo", "x@y.ec", "clave", "bloqueada")).exchange()
                .expectStatus().isEqualTo(423).expectBody().jsonPath("$.code").isEqualTo("CUENTA_BLOQUEADA");
    }

    @Test
    void elIngresoTieneLimiteDeIntentosPorOrigen() {
        int rechazados = 0;
        for (int i = 0; i < 15; i++) {
            int estado = post("/api/v1/auth/login", null, Map.of("correo", "x@y.ec", "clave", "mal")).exchange()
                    .returnResult(String.class).getStatus().value();
            if (estado == 429) {
                rechazados++;
            }
        }
        assertThat(rechazados).isGreaterThanOrEqualTo(1);
    }

    @Test
    void laSalidaCierraLaSesionEnIdentidadYBorraLaCookie() {
        var r = post("/api/v1/auth/logout", "tok-ok", null).exchange();
        r.expectStatus().isNoContent();
        assertThat(r.returnResult(String.class).getResponseHeaders().getFirst("Set-Cookie")).contains("sid=;").contains("Max-Age=0");
        assertThat(identidad.tokensCerrados).singleElement().asString().contains("tok-ok");
    }

    // ---------- Sesión y token interno ----------

    @Test
    void sinCookieOConCookieInvalidaRespondeNoAutenticadoYBorraLaCookie() {
        get("/api/v1/equipo", null).exchange().expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("NO_AUTENTICADO");
        var r = get("/api/v1/equipo", "tok-inventado").exchange();
        r.expectStatus().isUnauthorized();
        assertThat(r.returnResult(String.class).getResponseHeaders().getFirst("Set-Cookie")).contains("Max-Age=0");
    }

    @Test
    void conSesionValidaElServicioRecibeUnTokenInternoFirmadoYNuncaLaCookie() {
        get("/api/v1/equipo", "tok-ok").header("X-Token-Interno", "falsificado").header("X-Token-Servicio", "falso")
                .exchange().expectStatus().isOk();

        String token = identidad.ultimoTokenInterno;
        assertThat(token).isNotNull().isNotEqualTo("falsificado");
        ContextoUsuario ctx = new VerificadorTokenInterno((ECPublicKey) PAR.getPublic(), Clock.systemUTC(), "gateway").verificar(token);
        assertThat(ctx.negocioId()).isEqualTo(42L);
        assertThat(ctx.tipo()).isEqualTo(TipoCuenta.NEGOCIO);
        assertThat(ctx.esDueno()).isTrue();
        assertThat(ctx.permisos()).containsExactly("ADMINISTRAR_EQUIPO");
        assertThat(ctx.locales()).containsExactly(1L);
        assertThat(ctx.sesionId()).isEqualTo(9L);
        assertThat(identidad.ultimaCookieRecibida).isNull();
    }

    @Test
    void laIntrospeccionSeHaceEnCadaPeticionSinCache() {
        get("/api/v1/equipo", "tok-ok").exchange().expectStatus().isOk();
        get("/api/v1/equipo", "tok-ok").exchange().expectStatus().isOk();
        assertThat(identidad.llamadas.stream().filter(l -> l.endsWith("/internal/sesiones/introspeccion"))).hasSize(2);
    }

    @Test
    void elGatewayLlamaAIdentidadConUnTokenDeServicioConAudienciaIdentidad() {
        get("/api/v1/equipo", "tok-ok").exchange().expectStatus().isOk();
        var llamada = new VerificadorTokenServicio((ECPublicKey) PAR.getPublic(), Clock.systemUTC(), "identidad")
                .verificar(identidad.ultimoEncabezadoServicio);
        assertThat(llamada.origen()).isEqualTo("gateway");
    }

    @Test
    void unaCaidaDeIdentidadNuncaDejaPasarLaPeticion() {
        get("/api/v1/equipo", "tok-caido").exchange().expectStatus().isEqualTo(503)
                .expectBody().jsonPath("$.code").isEqualTo("SERVICIO_NO_DISPONIBLE");
    }

    @Test
    void laCookieDeOtraSuperficieNoSirve() {
        get("/api/v1/equipo", "tok-admin").exchange().expectStatus().isUnauthorized();
    }

    // ---------- Estado del negocio y pendientes ----------

    @Test
    void unNegocioSuspendidoEsRechazadoConSusDatosDeContacto() {
        get("/api/v1/equipo", "tok-susp").exchange().expectStatus().isForbidden().expectBody()
                .jsonPath("$.code").isEqualTo("NEGOCIO_SUSPENDIDO").jsonPath("$.contacto").isNotEmpty();
        assertThat(identidad.ultimoTokenInterno).isNull();
    }

    @Test
    void conClaveTemporalSoloSePuedeCambiarLaClave() {
        get("/api/v1/equipo", "tok-temp").exchange().expectStatus().isForbidden()
                .expectBody().jsonPath("$.code").isEqualTo("CAMBIO_CONTRASENA_REQUERIDO");
        get("/api/v1/cuenta/yo", "tok-temp").exchange().expectStatus().isOk();
        post("/api/v1/cuenta/clave", "tok-temp", Map.of("claveActual", "a", "claveNueva", "b")).exchange().expectStatus().isOk();
    }

    @Test
    void conTerminosPendientesSoloSePuedenAceptar() {
        get("/api/v1/equipo", "tok-terminos").exchange().expectStatus().isForbidden()
                .expectBody().jsonPath("$.code").isEqualTo("TERMINOS_PENDIENTES");
        post("/api/v1/cuenta/terminos", "tok-terminos", null).exchange().expectStatus().isOk();
    }

    // ---------- CSRF, versión y recuperación ----------

    @Test
    void lasPeticionesQueCambianDatosExigenElEncabezadoYUnOrigenPropio() {
        web.post().uri("/api/v1/cuenta/terminos").header("X-App-Version", "2.1.0").cookie("sid", "tok-ok").exchange()
                .expectStatus().isForbidden();
        post("/api/v1/cuenta/terminos", "tok-ok", null).header("Origin", "https://malo.example").exchange().expectStatus().isForbidden();
        post("/api/v1/cuenta/terminos", "tok-ok", null).header("Origin", "https://app.stockapp.ec").exchange().expectStatus().isOk();
    }

    @Test
    void unClienteConVersionAnteriorRecibe426() {
        web.get().uri("/api/v1/equipo").header("X-App-Version", "1.9.9").cookie("sid", "tok-ok").exchange()
                .expectStatus().isEqualTo(426).expectBody().jsonPath("$.code").isEqualTo("CLIENTE_DESACTUALIZADO");
        web.get().uri("/api/v1/equipo").header("X-App-Version", "2.0.0").cookie("sid", "tok-ok").exchange().expectStatus().isOk();
        web.get().uri("/api/v1/equipo").header("X-App-Version", "10.0.0").cookie("sid", "tok-ok").exchange().expectStatus().isOk();
    }

    @Test
    void laRecuperacionDeAccesoNoRequiereSesionYRespondeSiempreIgual() {
        post("/api/v1/auth/recuperacion/solicitar", null, Map.of("correo", "cualquiera@tienda.ec")).exchange().expectStatus().isAccepted();
        post("/api/v1/auth/recuperacion/restablecer", null, Map.of("token", "t", "claveNueva", "Nueva-Clave-123")).exchange()
                .expectStatus().isNoContent();
    }

    @Test
    void laCorrelacionSeDevuelveYSeRechazaUnValorPeligroso() {
        var r = get("/api/v1/equipo", "tok-ok").header("X-Correlation-Id", "abc-123").exchange();
        assertThat(r.returnResult(String.class).getResponseHeaders().getFirst("X-Correlation-Id")).isEqualTo("abc-123");
        var r2 = get("/api/v1/equipo", "tok-ok").header("X-Correlation-Id", "malo con espacios").exchange();
        assertThat(r2.returnResult(String.class).getResponseHeaders().getFirst("X-Correlation-Id")).isNotEqualTo("malo con espacios").isNotBlank();
    }
}
