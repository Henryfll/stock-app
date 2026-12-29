package ec.stockapp.gateway.seguridad;

import ec.stockapp.gateway.sesion.FiltroDeSesion;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Firma el contexto resuelto de la petición y lo envía al servicio destino como token interno de vida corta. */
@Component
public class TokenInternoFiltro implements GlobalFilter, Ordered {

    private final Firmante firmante;

    public TokenInternoFiltro(Firmante firmante) {
        this.firmante = firmante;
    }

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain cadena) {
        ContextoUsuario contexto = exchange.getAttribute(FiltroDeSesion.ATRIBUTO_CONTEXTO);
        ServerHttpRequest peticion = exchange.getRequest().mutate().headers(h -> {
            h.remove("X-Token-Interno");
            h.remove("X-Token-Servicio");
            h.remove("Cookie"); // la sesión es del gateway: ningún servicio recibe la cookie
            if (contexto != null) {
                h.set("X-Token-Interno", firmante.tokenInterno(contexto));
            }
        }).build();
        return cadena.filter(exchange.mutate().request(peticion).build());
    }
}
