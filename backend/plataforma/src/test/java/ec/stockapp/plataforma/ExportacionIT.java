package ec.stockapp.plataforma;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EmisorTokenInterno;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import ec.stockapp.kerneldatos.almacen.AlmacenObjetos;
import ec.stockapp.plataforma.exportacion.ServicioExportaciones;
import ec.stockapp.plataforma.soporte.BasePlataformaIT;
import ec.stockapp.plataforma.soporte.ConfiguracionDePrueba;
import ec.stockapp.plataforma.soporte.ConfiguracionDePrueba.ExportacionFalsa;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** «Descargar mis datos»: solo el dueño, en segundo plano, con un enlace firmado de vida corta y registrado en la bandeja de acciones. */
@Import(ConfiguracionDePrueba.class)
class ExportacionIT extends BasePlataformaIT {

    @Value("${local.server.port}") int puerto;
    @Autowired JdbcClient jdbc;
    @Autowired ExportacionFalsa partes;
    @Autowired ServicioExportaciones servicio;
    @Autowired AlmacenObjetos almacen;

    final EmisorTokenInterno emisor = new EmisorTokenInterno(clavePrivada(), Clock.systemUTC(), Duration.ofSeconds(45), "gateway");
    final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE exportacion, alta_negocio, negocio, registro_admin_local, evento_salida RESTART IDENTITY CASCADE").update();
        jdbc.sql("SET session_replication_role = origin").update();
        for (long n : new long[] {1, 2}) {
            jdbc.sql("""
                    INSERT INTO negocio (ruc, razon_social, nombre_comercial, tipo_contribuyente, regimen, tipo_negocio_id, estado, dueno_correo, dueno_nombre, creado_por)
                    VALUES (:ruc, 'X', 'X', 'PERSONA_NATURAL', 'GENERAL', (SELECT min(id) FROM tipo_negocio), 'ACTIVO', 'a@b.ec', 'A', 1)
                    """).param("ruc", "17100340650" + (n == 1 ? "01" : "02")).update();
        }
        partes.falla = false;
        partes.archivoMalo = null;
        partes.llamadas.clear();
    }

    private String token(long negocio, boolean dueno, TipoCuenta tipo) {
        return emisor.emitir(new ContextoUsuario(5 + negocio, tipo, tipo == TipoCuenta.NEGOCIO ? negocio : null, 1L, dueno, tipo == TipoCuenta.NEGOCIO ? EstadoNegocio.ACTIVO : null, Set.of(), Set.of(), 1L));
    }

    private String dueno(long n) {
        return token(n, true, TipoCuenta.NEGOCIO);
    }

    private RestClient http() {
        return RestClient.builder().baseUrl("http://localhost:" + puerto).build();
    }

    private record R(int estado, JsonNode cuerpo, byte[] bytes) {
    }

    private R llamar(HttpMethod m, String ruta, String token) {
        var p = http().method(m).uri(ruta).contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            p = p.header("X-Token-Interno", token);
        }
        return p.exchange((q, r) -> {
            byte[] b = r.getBody().readAllBytes();
            JsonNode cuerpo = null;
            try {
                cuerpo = b.length == 0 ? null : json.readTree(b);
            } catch (RuntimeException e) {
                // binario
            }
            return new R(r.getStatusCode().value(), cuerpo, b);
        });
    }

    private static List<String> nombres(byte[] zip) throws Exception {
        List<String> nombres = new ArrayList<>();
        try (var z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            java.util.zip.ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                nombres.add(e.getName());
            }
        }
        return nombres;
    }

    @Test
    void elDuenoPideSusDatosYDescargaUnSoloZipConLasDosPartes() throws Exception {
        R pedido = llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1));
        assertThat(pedido.estado()).isEqualTo(202);
        long id = pedido.cuerpo().get("id").asLong();
        R lista = llamar(HttpMethod.GET, "/api/v1/exportaciones/" + id, dueno(1));
        assertThat(lista.cuerpo().get("estado").asString()).isEqualTo("LISTA");
        assertThat(lista.cuerpo().get("bytes").asLong()).isPositive();
        String enlace = lista.cuerpo().get("enlace").asString();
        assertThat(enlace).contains("/api/v1/exportaciones/" + id + "/archivo").contains("firma=");

        R archivo = llamar(HttpMethod.GET, enlace, dueno(1));
        assertThat(archivo.estado()).isEqualTo(200);
        assertThat(nombres(archivo.bytes())).containsExactlyInAnyOrder("LEEME.txt", "inventario/inventario_datos.csv", "identidad/identidad_datos.csv");
        assertThat(partes.llamadas).containsExactlyInAnyOrder("inventario:1", "identidad:1");
    }

    @Test
    void soloElDuenoPuedePedirla() {
        assertThat(llamar(HttpMethod.POST, "/api/v1/exportaciones", token(1, false, TipoCuenta.NEGOCIO)).estado()).as("empleado").isEqualTo(403);
        assertThat(llamar(HttpMethod.POST, "/api/v1/exportaciones", token(1, false, TipoCuenta.ADMINISTRADOR)).estado()).as("administrador").isEqualTo(403);
        assertThat(llamar(HttpMethod.POST, "/api/v1/exportaciones", null).estado()).isEqualTo(401);
        assertThat(llamar(HttpMethod.GET, "/api/v1/exportaciones", token(1, false, TipoCuenta.NEGOCIO)).estado()).isEqualTo(403);
        assertThat(jdbc.sql("SELECT count(*) FROM exportacion").query(Long.class).single()).isZero();
    }

    @Test
    void elEnlaceNoSirveManipuladoVencidoNiParaOtroNegocioYLosNegociosNoSeVen() {
        long id = llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1)).cuerpo().get("id").asLong();
        String enlace = llamar(HttpMethod.GET, "/api/v1/exportaciones/" + id, dueno(1)).cuerpo().get("enlace").asString();

        assertThat(llamar(HttpMethod.GET, enlace.replace("negocio=1", "negocio=2"), dueno(2)).estado()).as("otro negocio").isEqualTo(400);
        assertThat(llamar(HttpMethod.GET, enlace.replaceAll("firma=.{4}", "firma=0000"), dueno(1)).estado()).as("firma alterada").isEqualTo(400);
        assertThat(llamar(HttpMethod.GET, enlace.replaceAll("vence=\\d+", "vence=99999999999"), dueno(1)).estado()).as("vencimiento alterado").isEqualTo(400);
        long pasado = java.time.Instant.now().getEpochSecond() - 60;
        assertThat(llamar(HttpMethod.GET, "/api/v1/exportaciones/" + id + "/archivo?negocio=1&vence=" + pasado + "&firma=x", dueno(1)).estado()).as("vencido").isEqualTo(400);
        assertThat(llamar(HttpMethod.GET, "/api/v1/exportaciones/" + id, dueno(2)).estado()).as("el otro negocio no la ve").isEqualTo(404);
        assertThat(llamar(HttpMethod.GET, "/api/v1/exportaciones", dueno(2)).cuerpo()).isEmpty();
    }

    @Test
    void siUnaParteFallaLaSolicitudQuedaFallidaSinArchivoYSePuedeReintentar() {
        partes.falla = true;
        long id = llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1)).cuerpo().get("id").asLong();
        JsonNode v = llamar(HttpMethod.GET, "/api/v1/exportaciones/" + id, dueno(1)).cuerpo();
        assertThat(v.get("estado").asString()).isEqualTo("FALLIDA");
        assertThat(v.has("enlace")).isFalse();
        assertThat(jdbc.sql("SELECT clave_objeto FROM exportacion").query(String.class).optional()).isEmpty();
        partes.falla = false;
        long otra = llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1)).cuerpo().get("id").asLong();
        assertThat(otra).isNotEqualTo(id);
        assertThat(llamar(HttpMethod.GET, "/api/v1/exportaciones/" + otra, dueno(1)).cuerpo().get("estado").asString()).isEqualTo("LISTA");
    }

    @Test
    void unNombreDeArchivoMaliciosoEnUnaParteAbortaLaExportacion() {
        partes.archivoMalo = "../../etc/passwd";
        long id = llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1)).cuerpo().get("id").asLong();
        assertThat(llamar(HttpMethod.GET, "/api/v1/exportaciones/" + id, dueno(1)).cuerpo().get("estado").asString()).isEqualTo("FALLIDA");
    }

    @Test
    void pedirOtraMientrasHayUnaEnCursoDevuelveLaMismaYHayTopeDiario() {
        jdbc.sql("INSERT INTO exportacion (negocio_id, solicitada_por, estado) VALUES (1, 6, 'PENDIENTE')").update();
        R otra = llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1));
        assertThat(otra.estado()).isEqualTo(202);
        assertThat(otra.cuerpo().get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(jdbc.sql("SELECT count(*) FROM exportacion").query(Long.class).single()).isEqualTo(1);

        jdbc.sql("UPDATE exportacion SET estado = 'FALLIDA'").update();
        for (int i = 0; i < 4; i++) {
            jdbc.sql("INSERT INTO exportacion (negocio_id, solicitada_por, estado) VALUES (1, 6, 'FALLIDA')").update();
        }
        assertThat(llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1)).estado()).as("sexta en un día").isEqualTo(429);
        assertThat(llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(2)).estado()).as("otro negocio no se afecta").isEqualTo(202);
    }

    @Test
    void cadaSolicitudQuedaEnLaBandejaDelRegistroDeAcciones() {
        long id = llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1)).cuerpo().get("id").asLong();
        String datos = jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'AccionRegistrada'").query(String.class).single();
        assertThat(datos).contains("EXPORTACION_SOLICITADA").contains("\"exportacionId\": " + id).contains("actorCuentaId");
    }

    @Test
    void laPurgaBorraLosArchivosVencidosYDaPorFallidasLasEnCursoViejas() {
        long id = llamar(HttpMethod.POST, "/api/v1/exportaciones", dueno(1)).cuerpo().get("id").asLong();
        String clave = jdbc.sql("SELECT clave_objeto FROM exportacion WHERE id = :id").param("id", id).query(String.class).single();
        assertThat(almacen.leer(clave)).isNotNull();
        servicio.purgar();
        assertThat(almacen.leer(clave)).as("todavía vigente").isNotNull();

        jdbc.sql("UPDATE exportacion SET expira_en = now() - interval '1 minute'").update();
        jdbc.sql("INSERT INTO exportacion (negocio_id, solicitada_por, estado, solicitada_en) VALUES (2, 7, 'PENDIENTE', now() - interval '2 hours')").update();
        servicio.purgar();
        assertThat(almacen.leer(clave)).isNull();
        assertThat(jdbc.sql("SELECT estado FROM exportacion WHERE id = :id").param("id", id).query(String.class).single()).isEqualTo("PURGADA");
        assertThat(jdbc.sql("SELECT estado FROM exportacion WHERE negocio_id = 2").query(String.class).single()).isEqualTo("FALLIDA");
        assertThat(llamar(HttpMethod.GET, "/api/v1/exportaciones/" + id, dueno(1)).cuerpo().has("enlace")).isFalse();
    }
}
