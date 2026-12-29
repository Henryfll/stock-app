package ec.stockapp.plataforma;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EmisorTokenInterno;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import ec.stockapp.plataforma.soporte.BasePlataformaIT;
import ec.stockapp.plataforma.soporte.ConfiguracionDePrueba;
import ec.stockapp.plataforma.soporte.IdentidadFalsa;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

/** La superficie del administrador: solo administradores, con reautenticación en lo sensible, y el alta de punta a punta. */
@Import(ConfiguracionDePrueba.class)
class AccesoAdminHttpIT extends BasePlataformaIT {

    @Value("${local.server.port}") int puerto;
    @Autowired JdbcClient jdbc;
    @Autowired IdentidadFalsa identidad;

    final EmisorTokenInterno emisor = new EmisorTokenInterno(clavePrivada(), Clock.systemUTC(), Duration.ofSeconds(45), "gateway");

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE alta_negocio, negocio, registro_admin_local, evento_salida RESTART IDENTITY CASCADE").update();
        jdbc.sql("SET session_replication_role = origin").update();
        jdbc.sql("DELETE FROM forma_pago WHERE id > 3").update();
        identidad.reiniciar();
    }

    private String admin(Long reautenticadaHasta) {
        return emisor.emitir(new ContextoUsuario(1, TipoCuenta.ADMINISTRADOR, null, null, false, null, Set.of(), Set.of(), 1L, reautenticadaHasta));
    }

    private String dueno() {
        return emisor.emitir(new ContextoUsuario(5, TipoCuenta.NEGOCIO, 1L, 1L, true, EstadoNegocio.ACTIVO, Set.of("ADMINISTRAR_EQUIPO"), Set.of(), 1L));
    }

    private int estado(HttpMethod metodo, String ruta, String token, Object cuerpo) {
        var peticion = RestClient.builder().baseUrl("http://localhost:" + puerto).build().method(metodo).uri(ruta).contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            peticion = peticion.header("X-Token-Interno", token);
        }
        if (cuerpo != null) {
            peticion = peticion.body(cuerpo);
        }
        return peticion.exchange((q, r) -> r.getStatusCode().value());
    }

    private <T> T cuerpo(HttpMethod metodo, String ruta, String token, Object cuerpo, Class<T> tipo) {
        var peticion = RestClient.builder().baseUrl("http://localhost:" + puerto).build().method(metodo).uri(ruta)
                .contentType(MediaType.APPLICATION_JSON).header("X-Token-Interno", token);
        return (cuerpo == null ? peticion : peticion.body(cuerpo)).retrieve().body(tipo);
    }

    @Test
    void ningunaRutaDelPanelSirveSinSerAdministrador() {
        for (String ruta : new String[] {"/admin/api/v1/negocios", "/admin/api/v1/resumen", "/admin/api/v1/tarifas-iva", "/admin/api/v1/formas-pago",
                "/admin/api/v1/tipos-negocio", "/admin/api/v1/contacto-soporte", "/admin/api/v1/registro"}) {
            assertThat(estado(HttpMethod.GET, ruta, null, null)).as(ruta + " sin token").isEqualTo(401);
            assertThat(estado(HttpMethod.GET, ruta, dueno(), null)).as(ruta + " como dueño").isEqualTo(403);
            assertThat(estado(HttpMethod.GET, ruta, admin(null), null)).as(ruta + " como administrador").isEqualTo(200);
        }
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/negocios", dueno(), Map.of())).isEqualTo(403);
    }

    @Test
    void laBajaYLosCambiosDeTarifaExigenReautenticacionVigente() {
        long vigente = Instant.now().getEpochSecond() + 120;
        long vencida = Instant.now().getEpochSecond() - 5;
        var tarifa = Map.of("nombre", "IVA 8 %", "clase", "GRAVADA", "porcentaje", 8, "rigeDesde", "2027-06-01");

        assertThat(estado(HttpMethod.POST, "/admin/api/v1/tarifas-iva", admin(null), tarifa)).isEqualTo(401);
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/tarifas-iva", admin(vencida), tarifa)).isEqualTo(401);
        assertThat(estado(HttpMethod.PUT, "/admin/api/v1/tarifas-iva/1", admin(null), Map.of("porcentaje", 14))).isEqualTo(401);
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/tarifas-iva/1/desactivar", admin(null), Map.of("reemplazadaPor", 2))).isEqualTo(401);
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/negocios/1/baja", admin(null), Map.of("motivo", "x", "confirmacionRuc", "x"))).isEqualTo(401);
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/tarifas-iva", admin(vigente), tarifa)).isEqualTo(200);
        // suspender, reactivar y las formas de pago no la exigen
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/formas-pago", admin(null), Map.of("nombre", "Cheque"))).isEqualTo(200);
    }

    @Test
    void elAltaPorHttpEntregaLaClaveUnaVezYElRegistroLaDescribeSinSecretos() {
        var cuerpo = Map.<String, Object>ofEntries(Map.entry("ruc", "1710034065001"), Map.entry("razonSocial", "Luis Pérez"),
                Map.entry("nombreComercial", "Tienda Luis"), Map.entry("tipoContribuyente", "PERSONA_NATURAL"), Map.entry("regimen", "RIMPE_NEGOCIO_POPULAR"),
                Map.entry("tipoNegocioId", 1), Map.entry("duenoCorreo", "luis@tienda.ec"), Map.entry("duenoNombre", "Luis Pérez"));

        String respuesta = cuerpo(HttpMethod.POST, "/admin/api/v1/negocios", admin(null), cuerpo, String.class);
        assertThat(respuesta).contains("\"estado\":\"ACTIVO\"").contains("claveTemporal\":\"Temp-");

        String avance = cuerpo(HttpMethod.GET, "/admin/api/v1/negocios/1/alta", admin(null), null, String.class);
        assertThat(avance).contains("\"identidad\":\"HECHO\"").doesNotContain("Temp-");
        String registro = cuerpo(HttpMethod.GET, "/admin/api/v1/registro?negocioId=1", admin(null), null, String.class);
        assertThat(registro).contains("NEGOCIO_ALTA_COMPLETADA").doesNotContain("Temp-");
        var peticion = RestClient.builder().baseUrl("http://localhost:" + puerto).build().get().uri("/admin/api/v1/negocios?texto={t}", "tienda luis")
                .header("X-Token-Interno", admin(null));
        assertThat(peticion.retrieve().body(String.class)).contains("\"total\":1");
    }

    @Test
    void losDatosInvalidosSeRechazanConError4xx() {
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/negocios", admin(null), Map.of("ruc", "123"))).isEqualTo(400);
        var rucMalo = Map.<String, Object>ofEntries(Map.entry("ruc", "1710034066001"), Map.entry("razonSocial", "X"), Map.entry("nombreComercial", "X"),
                Map.entry("tipoContribuyente", "PERSONA_NATURAL"), Map.entry("regimen", "GENERAL"), Map.entry("tipoNegocioId", 1),
                Map.entry("duenoCorreo", "a@b.ec"), Map.entry("duenoNombre", "A"));
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/negocios", admin(null), rucMalo)).isEqualTo(422);
        assertThat(estado(HttpMethod.GET, "/admin/api/v1/negocios/999", admin(null), null)).isEqualTo(404);
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/negocios/999/suspender", admin(null), Map.of("motivo", "x"))).isEqualTo(404);
        assertThat(estado(HttpMethod.POST, "/admin/api/v1/negocios/999/suspender", admin(null), Map.of())).isEqualTo(400);
    }

    @Test
    void lasSolicitudesMalHechasSonErroresDelClienteNoDelServidor() {
        assertThat(estado(HttpMethod.GET, "/admin/api/v1/no-existe", admin(null), null)).isEqualTo(404);
        assertThat(estado(HttpMethod.DELETE, "/admin/api/v1/negocios", admin(null), null)).isEqualTo(405);
        assertThat(estado(HttpMethod.GET, "/admin/api/v1/negocios/abc", admin(null), null)).isEqualTo(400);
        assertThat(estado(HttpMethod.GET, "/admin/api/v1/registro?limite=muchos", admin(null), null)).isEqualTo(400);
    }
}
