package ec.stockapp.gateway.error;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

/** Convierte cualquier error del gateway en problem+json con código estable. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManejadorErrores implements WebExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadorErrores.class);

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        if (error instanceof ErrorNegocio e) {
            return Problemas.responder(exchange, e.codigo(), e.getMessage(), Map.of());
        }
        if (error instanceof ResponseStatusException e && e.getStatusCode().is4xxClientError()) {
            return Problemas.responder(exchange, CodigoError.VALIDACION, CodigoError.VALIDACION.mensaje(), Map.of());
        }
        if (error instanceof org.springframework.web.server.ServerWebInputException) {
            return Problemas.responder(exchange, CodigoError.VALIDACION, "No pudimos leer los datos enviados.", Map.of());
        }
        LOG.error("Error inesperado en el gateway", error);
        return Problemas.responder(exchange, CodigoError.ERROR_INTERNO);
    }
}
