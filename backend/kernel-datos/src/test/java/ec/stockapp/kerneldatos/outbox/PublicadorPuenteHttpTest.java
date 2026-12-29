package ec.stockapp.kerneldatos.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.kernel.seguridad.ClavesToken;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import ec.stockapp.kernel.seguridad.VerificadorTokenServicio;
import java.net.InetSocketAddress;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PublicadorPuenteHttpTest {

    record Recibido(String ruta, String token, String cuerpo) {
    }

    HttpServer servidor;
    final List<Recibido> recibidos = new CopyOnWriteArrayList<>();
    volatile int respuesta = 200;
    final java.security.KeyPair par = ClavesToken.generarPar();
    PublicadorPuenteHttp publicador;

    @BeforeEach
    void iniciar() throws Exception {
        servidor = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        servidor.createContext("/", e -> {
            recibidos.add(new Recibido(e.getRequestURI().getPath(), e.getRequestHeaders().getFirst("X-Token-Servicio"),
                    new String(e.getRequestBody().readAllBytes())));
            e.sendResponseHeaders(respuesta, -1);
            e.close();
        });
        servidor.start();
        String base = "http://localhost:" + servidor.getAddress().getPort();
        var propiedades = new PropiedadesPuente("plataforma", "no-se-usa", List.of(
                new PropiedadesPuente.Destino(List.of("NegocioEstadoCambiado"), base + "/identidad", "identidad", "referencias"),
                new PropiedadesPuente.Destino(List.of("NegocioEstadoCambiado", "TarifaIvaCambiada"), base + "/inventario", "inventario", "referencias"),
                new PropiedadesPuente.Destino(List.of("*"), base + "/auditoria", "auditoria", "eventos")));
        publicador = new PublicadorPuenteHttp(propiedades,
                new EmisorTokenServicio("plataforma", (ECPrivateKey) par.getPrivate(), Clock.systemUTC(), Duration.ofMinutes(1)),
                JsonMapper.builder().findAndAddModules().build());
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private static SobreEvento evento(String tipo) {
        return SobreEvento.nuevo(tipo, 7L, Instant.parse("2027-03-01T10:00:00Z"), 3, "{\"estado\":\"SUSPENDIDO\"}");
    }

    @Test
    void entregaCadaEventoSoloALosDestinosQueLoReciben() {
        publicador.publicar(evento("NegocioEstadoCambiado"));
        publicador.publicar(evento("TarifaIvaCambiada"));

        assertThat(recibidos).extracting(Recibido::ruta).containsExactlyInAnyOrder("/identidad", "/inventario", "/auditoria", "/inventario", "/auditoria");
    }

    @Test
    void elTokenLoFirmaPlataformaParaLaAudienciaYLaOperacionDelDestino() {
        publicador.publicar(evento("NegocioEstadoCambiado"));

        Recibido aIdentidad = recibidos.stream().filter(r -> r.ruta().equals("/identidad")).findFirst().orElseThrow();
        var llamada = new VerificadorTokenServicio((ECPublicKey) par.getPublic(), Clock.systemUTC(), "identidad").verificar(aIdentidad.token());
        assertThat(llamada.origen()).isEqualTo("plataforma");
        assertThat(llamada.permite("referencias")).isTrue();
        assertThat(llamada.permite("eventos")).isFalse();
        assertThatThrownBy(() -> new VerificadorTokenServicio((ECPublicKey) par.getPublic(), Clock.systemUTC(), "inventario").verificar(aIdentidad.token()))
                .as("el token de un destino no sirve en otro").isNotNull();
    }

    @Test
    void elCuerpoEsElSobreCompletoQueLosConsumidoresLeen() {
        publicador.publicar(evento("NegocioEstadoCambiado"));
        String cuerpo = recibidos.get(0).cuerpo();
        assertThat(cuerpo).contains("\"tipo\":\"NegocioEstadoCambiado\"").contains("\"negocioId\":7").contains("\"versionObjeto\":3")
                .contains("SUSPENDIDO");
    }

    @Test
    void siUnDestinoFallaLanzaParaQueElRelevoReintente() {
        respuesta = 503;
        assertThatThrownBy(() -> publicador.publicar(evento("NegocioEstadoCambiado"))).isInstanceOf(IllegalStateException.class).hasMessageContaining("503");
    }

    @Test
    void siNadieEscuchaElTipoNoHaceNada() {
        var vacio = new PublicadorPuenteHttp(new PropiedadesPuente("x", "x", List.of()), null, JsonMapper.builder().build());
        vacio.publicar(evento("Cualquiera"));
        assertThat(recibidos).isEmpty();
    }
}
