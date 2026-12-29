package ec.stockapp.auditorianotificaciones;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.auditorianotificaciones.registro.ServicioRegistro;
import ec.stockapp.auditorianotificaciones.soporte.BaseAuditoriaIT;
import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EmisorTokenInterno;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

class AccesoHttpIT extends BaseAuditoriaIT {

    @Value("${local.server.port}") int puerto;
    @Autowired JdbcClient jdbc;
    @Autowired ServicioRegistro registro;

    final EmisorTokenInterno usuarios = new EmisorTokenInterno(clavePrivada(), Clock.systemUTC(), Duration.ofSeconds(45), "gateway");
    final EmisorTokenServicio servicios = new EmisorTokenServicio("identidad", clavePrivada(), Clock.systemUTC(), Duration.ofMinutes(2));

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE registro_accion, registro_admin, correo RESTART IDENTITY").update();
        jdbc.sql("SET session_replication_role = origin").update();
    }

    RestClient http() {
        return RestClient.builder().baseUrl("http://localhost:" + puerto).build();
    }

    private String token(long negocio, Set<String> permisos) {
        return usuarios.emitir(new ContextoUsuario(1, TipoCuenta.NEGOCIO, negocio, 1L, false, EstadoNegocio.ACTIVO, permisos, Set.of(), 1L));
    }

    private int estado(String ruta, String token) {
        return http().get().uri(ruta).header("X-Token-Interno", token == null ? "" : token).exchange((q, r) -> r.getStatusCode().value());
    }

    private void sembrar(Long negocio, String accion) {
        registro.registrarAccion(new SobreEvento(UUID.randomUUID(), "AccionRegistrada", 1, negocio, Instant.now(), 0,
                "{\"actorCuentaId\":7,\"accion\":\"" + accion + "\",\"detalle\":{}}"));
    }

    @Test
    void soloQuienTieneElPermisoReservadoVeElRegistro() {
        assertThat(estado("/api/v1/auditoria/acciones", null)).isEqualTo(401);
        assertThat(estado("/api/v1/auditoria/acciones", token(1, Set.of("VER_STOCK")))).isEqualTo(403);
        assertThat(estado("/api/v1/auditoria/acciones", token(1, Set.of("VER_REGISTRO_DE_ACCIONES")))).isEqualTo(200);
    }

    @Test
    void elNegocioSaleDelTokenYNoDeLosParametros() {
        sembrar(1L, "DEL_NEGOCIO_UNO");
        sembrar(2L, "DEL_NEGOCIO_DOS");
        String comoNegocio2 = token(2, Set.of("VER_REGISTRO_DE_ACCIONES"));

        String cuerpo = http().get().uri("/api/v1/auditoria/acciones?negocioId=1&negocio_id=1").header("X-Token-Interno", comoNegocio2)
                .retrieve().body(String.class);

        assertThat(cuerpo).contains("DEL_NEGOCIO_DOS").doesNotContain("DEL_NEGOCIO_UNO");
    }

    @Test
    void elPuenteDeEventosExigeTokenDeServicioConLaOperacion() {
        var evento = Map.of("id", UUID.randomUUID().toString(), "tipo", "AccionRegistrada", "versionEsquema", 1, "negocioId", 1,
                "ocurridoEn", "2027-03-01T10:00:00Z", "versionObjeto", 0, "datos", "{\"actorCuentaId\":7,\"accion\":\"X\",\"detalle\":{}}");
        java.util.function.Function<String, Integer> enviar = t -> http().post().uri("/internal/eventos")
                .header("X-Token-Servicio", t).contentType(MediaType.APPLICATION_JSON).body(evento)
                .exchange((q, r) -> r.getStatusCode().value());

        assertThat(enviar.apply("basura")).isEqualTo(401);
        assertThat(enviar.apply(servicios.emitir("auditoria", List.of("otra")))).isEqualTo(403);
        assertThat(enviar.apply(servicios.emitir("auditoria", List.of("eventos")))).isEqualTo(200);
        assertThat(enviar.apply(servicios.emitir("auditoria", List.of("eventos")))).isEqualTo(200); // repetido: no duplica
        assertThat(jdbc.sql("SELECT count(*) FROM registro_accion").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void unTipoDeEventoQueNoConsumeSeRechaza() {
        var evento = Map.of("id", UUID.randomUUID().toString(), "tipo", "VentaRegistrada", "versionEsquema", 1, "negocioId", 1,
                "ocurridoEn", "2027-03-01T10:00:00Z", "versionObjeto", 0, "datos", "{}");
        int estado = http().post().uri("/internal/eventos").header("X-Token-Servicio", servicios.emitir("auditoria", List.of("eventos")))
                .contentType(MediaType.APPLICATION_JSON).body(evento).exchange((q, r) -> r.getStatusCode().value());
        assertThat(estado).isEqualTo(400);
    }
}
