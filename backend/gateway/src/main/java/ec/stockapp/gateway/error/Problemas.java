package ec.stockapp.gateway.error;

import ec.stockapp.kernel.errores.CodigoError;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** Respuestas de error del gateway en {@code application/problem+json}, con el mismo formato que los servicios. */
public final class Problemas {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Problemas() {
    }

    public static Mono<Void> responder(ServerWebExchange exchange, CodigoError codigo) {
        return responder(exchange, codigo, codigo.mensaje(), Map.of());
    }

    public static Mono<Void> responder(ServerWebExchange exchange, CodigoError codigo, String detalle, Map<String, Object> extra) {
        ServerHttpResponse respuesta = exchange.getResponse();
        if (respuesta.isCommitted()) {
            return Mono.empty();
        }
        respuesta.setStatusCode(HttpStatusCode.valueOf(codigo.estadoHttp()));
        respuesta.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        Map<String, Object> cuerpo = new java.util.LinkedHashMap<>();
        cuerpo.put("type", "about:blank");
        cuerpo.put("title", codigo.name());
        cuerpo.put("status", codigo.estadoHttp());
        cuerpo.put("detail", detalle);
        cuerpo.put("code", codigo.name());
        String correlacion = exchange.getRequest().getHeaders().getFirst("X-Correlation-Id");
        if (correlacion != null) {
            cuerpo.put("correlationId", correlacion);
        }
        cuerpo.putAll(extra);
        DataBuffer datos = respuesta.bufferFactory().wrap(JSON.writeValueAsString(cuerpo).getBytes(StandardCharsets.UTF_8));
        return respuesta.writeWith(Mono.just(datos));
    }

    static String correlacionActual() {
        return MDC.get("correlationId");
    }
}
