package ec.stockapp.inventarioventas.soporte;

import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EmisorTokenInterno;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cliente HTTP de pruebas: firma el token interno como lo haría el gateway y devuelve estado y cuerpo sin lanzar por los 4xx. */
public class Cliente {

    public record Respuesta(int estado, JsonNode cuerpo) {
        public String codigo() {
            return cuerpo == null || cuerpo.get("code") == null ? null : cuerpo.get("code").asString();
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;
    private final EmisorTokenInterno gateway;
    private final EmisorTokenServicio plataforma;

    public Cliente(int puerto, KeyPair gateway, KeyPair plataforma) {
        this.http = RestClient.builder().baseUrl("http://localhost:" + puerto).build();
        this.gateway = new EmisorTokenInterno((ECPrivateKey) gateway.getPrivate(), Clock.systemUTC(), Duration.ofSeconds(45), "gateway");
        this.plataforma = new EmisorTokenServicio("plataforma", (ECPrivateKey) plataforma.getPrivate(), Clock.systemUTC(), Duration.ofMinutes(2));
    }

    public String usuario(long negocioId, boolean dueno, Set<String> permisos, Set<Long> locales) {
        return gateway.emitir(new ContextoUsuario(10 + negocioId, TipoCuenta.NEGOCIO, negocioId, 1L, dueno, EstadoNegocio.ACTIVO, permisos, locales, 1L));
    }

    /** Igual que {@link #usuario}, pero con la cuenta indicada: distingue a varios vendedores del mismo negocio. */
    public String usuarioDeCuenta(long cuentaId, long negocioId, boolean dueno, Set<String> permisos, Set<Long> locales) {
        return gateway.emitir(new ContextoUsuario(cuentaId, TipoCuenta.NEGOCIO, negocioId, 1L, dueno, EstadoNegocio.ACTIVO, permisos, locales, 1L));
    }

    /** Dueño con todos los permisos. */
    public String dueno(long negocioId) {
        return usuario(negocioId, true, ec.stockapp.kernel.permisos.Permiso.todos().stream().map(Enum::name).collect(java.util.stream.Collectors.toSet()), Set.of());
    }

    public String servicio(String... operaciones) {
        return plataforma.emitir("inventario", List.of(operaciones));
    }

    public Respuesta llamar(HttpMethod metodo, String ruta, String tokenInterno, String tokenServicio, Object cuerpo) {
        var peticion = http.method(metodo).uri(ruta).contentType(MediaType.APPLICATION_JSON);
        if (tokenInterno != null) {
            peticion = peticion.header("X-Token-Interno", tokenInterno);
        }
        if (tokenServicio != null) {
            peticion = peticion.header("X-Token-Servicio", tokenServicio);
        }
        if (cuerpo != null) {
            peticion = peticion.body(cuerpo);
        }
        return peticion.exchange((q, r) -> {
            byte[] bytes = r.getBody().readAllBytes();
            return new Respuesta(r.getStatusCode().value(), bytes.length == 0 ? null : JSON.readTree(bytes));
        });
    }

    public Respuesta get(String ruta, String token) {
        return llamar(HttpMethod.GET, ruta, token, null, null);
    }

    public Respuesta post(String ruta, String token, Object cuerpo) {
        return llamar(HttpMethod.POST, ruta, token, null, cuerpo);
    }

    public Respuesta put(String ruta, String token, Object cuerpo) {
        return llamar(HttpMethod.PUT, ruta, token, null, cuerpo);
    }

    public Respuesta delete(String ruta, String token) {
        return llamar(HttpMethod.DELETE, ruta, token, null, null);
    }

    public Respuesta interno(String ruta, String tokenServicio, Object cuerpo) {
        return llamar(HttpMethod.POST, ruta, null, tokenServicio, cuerpo);
    }

    public record Binario(int estado, byte[] bytes, String tipo) {
    }

    /** Sube un archivo como multipart (campo {@code archivo}). */
    public Respuesta subir(String ruta, String token, String nombre, byte[] bytes) {
        return llamarMultipart(HttpMethod.POST, ruta, token, nombre, bytes);
    }

    public Respuesta llamarMultipart(HttpMethod metodo, String ruta, String token, String nombre, byte[] bytes) {
        var cuerpo = new org.springframework.util.LinkedMultiValueMap<String, Object>();
        cuerpo.add("archivo", new org.springframework.core.io.ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return nombre;
            }
        });
        var peticion = http.method(metodo).uri(ruta).contentType(MediaType.MULTIPART_FORM_DATA);
        if (token != null) {
            peticion = peticion.header("X-Token-Interno", token);
        }
        return peticion.body(cuerpo).exchange((q, r) -> {
            byte[] respuesta = r.getBody().readAllBytes();
            return new Respuesta(r.getStatusCode().value(), respuesta.length == 0 ? null : JSON.readTree(respuesta));
        });
    }

    public Binario descargar(String ruta, String token) {
        var peticion = http.get().uri(ruta);
        if (token != null) {
            peticion = peticion.header("X-Token-Interno", token);
        }
        return peticion.exchange((q, r) -> new Binario(r.getStatusCode().value(), r.getBody().readAllBytes(), String.valueOf(r.getHeaders().getContentType())));
    }

    /** Llamada de servicio a servicio que devuelve binario (por ejemplo un ZIP). */
    public Binario internoBinario(String ruta, String tokenServicio, Object cuerpo) {
        var peticion = http.post().uri(ruta).contentType(MediaType.APPLICATION_JSON);
        if (tokenServicio != null) {
            peticion = peticion.header("X-Token-Servicio", tokenServicio);
        }
        return peticion.body(cuerpo).exchange((q, r) -> new Binario(r.getStatusCode().value(), r.getBody().readAllBytes(), String.valueOf(r.getHeaders().getContentType())));
    }
}
