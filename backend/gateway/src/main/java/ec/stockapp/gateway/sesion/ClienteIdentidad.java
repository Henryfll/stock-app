package ec.stockapp.gateway.sesion;

import ec.stockapp.gateway.PropiedadesGateway;
import ec.stockapp.gateway.seguridad.Firmante;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/** Llamadas del gateway a {@code identidad-acceso}. La introspección no usa caché (sección 7.1). */
@Component
public class ClienteIdentidad {

    public record Introspeccion(long sesionId, long cuentaId, String tipo, String nombre, Long negocioId, Long membresiaId,
            boolean esDueno, String estadoNegocio, Set<String> permisos, Set<Long> locales, boolean claveTemporal,
            boolean terminosPendientes, Long reautenticadaHasta) {
    }

    public record ResultadoLogin(String token, boolean claveTemporal, boolean terminosPendientes, String tipo) {
    }

    private final WebClient cliente;
    private final Firmante firmante;

    public ClienteIdentidad(PropiedadesGateway propiedades, Firmante firmante) {
        this.cliente = WebClient.builder().baseUrl(propiedades.identidadUrl()).build();
        this.firmante = firmante;
    }

    private WebClient.RequestBodySpec post(String ruta) {
        return cliente.post().uri(ruta).header("X-Token-Servicio", firmante.tokenServicio("identidad"))
                .contentType(MediaType.APPLICATION_JSON);
    }

    /** Resuelve una sesión; vacío si no existe, venció o fue revocada. */
    public Mono<Introspeccion> introspeccionar(String token) {
        return post("/internal/sesiones/introspeccion").bodyValue(Map.of("token", token))
                .exchangeToMono(r -> {
                    if (r.statusCode().value() == 401) {
                        return r.releaseBody().then(Mono.<Introspeccion>empty());
                    }
                    return r.statusCode().isError() ? error(r) : r.bodyToMono(Introspeccion.class);
                })
                .onErrorMap(e -> !(e instanceof ErrorNegocio), e -> new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE));
    }

    public Mono<ResultadoLogin> iniciarSesion(String correo, String clave, String codigo, String tipo, String ip, String dispositivo) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("correo", correo);
        cuerpo.put("clave", clave);
        cuerpo.put("codigo", codigo);
        cuerpo.put("tipo", tipo);
        cuerpo.put("ip", ip);
        cuerpo.put("dispositivo", dispositivo);
        return post("/internal/auth/login").bodyValue(cuerpo)
                .exchangeToMono(r -> r.statusCode().isError() ? error(r) : r.bodyToMono(ResultadoLogin.class))
                .onErrorMap(e -> !(e instanceof ErrorNegocio), e -> new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE));
    }

    /** Confirma de nuevo la identidad del administrador; devuelve hasta cuándo vale (segundos desde 1970). */
    public Mono<Long> reautenticar(String token, String clave, String codigo, String ip) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("token", token);
        cuerpo.put("clave", clave);
        cuerpo.put("codigo", codigo);
        cuerpo.put("ip", ip);
        return post("/internal/sesiones/reautenticar").bodyValue(cuerpo)
                .exchangeToMono(r -> r.statusCode().isError() ? error(r)
                        : r.bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() { })
                                .map(m -> ((Number) m.get("reautenticadaHasta")).longValue()))
                .onErrorMap(e -> !(e instanceof ErrorNegocio), e -> new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE));
    }

    public Mono<Void> cerrarSesion(String token) {
        return post("/internal/sesiones/cerrar").bodyValue(Map.of("token", token))
                .exchangeToMono(r -> r.statusCode().isError() ? error(r) : r.releaseBody())
                .onErrorMap(e -> !(e instanceof ErrorNegocio), e -> new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE));
    }

    public Mono<Void> solicitarRecuperacion(String correo) {
        return enviar("/internal/auth/recuperacion/solicitar", Map.of("correo", correo));
    }

    public Mono<Void> restablecer(String token, String claveNueva) {
        return enviar("/internal/auth/recuperacion/restablecer", Map.of("token", token, "claveNueva", claveNueva));
    }

    private Mono<Void> enviar(String ruta, Map<String, String> cuerpo) {
        return post(ruta).bodyValue(cuerpo)
                .exchangeToMono(r -> r.statusCode().isError() ? error(r) : r.releaseBody())
                .onErrorMap(e -> !(e instanceof ErrorNegocio), e -> new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE));
    }

    /** Traduce el {@code code} del problem+json del servicio al mismo error del gateway. */
    private static <T> Mono<T> error(ClientResponse respuesta) {
        return respuesta.bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() { })
                .defaultIfEmpty(Map.of())
                .flatMap(cuerpo -> {
                    CodigoError codigo;
                    try {
                        codigo = CodigoError.valueOf(String.valueOf(cuerpo.get("code")));
                    } catch (IllegalArgumentException e) {
                        codigo = CodigoError.SERVICIO_NO_DISPONIBLE;
                    }
                    Object detalle = cuerpo.get("detail");
                    return Mono.error(new ErrorNegocio(codigo, detalle == null ? codigo.mensaje() : detalle.toString()));
                });
    }
}
