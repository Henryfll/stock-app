package ec.stockapp.gateway.sesion;

import ec.stockapp.gateway.PropiedadesGateway;
import ec.stockapp.gateway.error.Problemas;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseCookie;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Puerta de entrada de toda petición a la API (sección 3.3): correlación, versión mínima del cliente, defensa CSRF,
 * sesión (introspección en cada petición, sin caché) y decisiones previas al servicio (negocio suspendido, cambio de
 * contraseña y términos pendientes). Deja el contexto resuelto para que se firme el token interno.
 */
@Component
public class FiltroDeSesion implements WebFilter, Ordered {

    public static final String ATRIBUTO_CONTEXTO = FiltroDeSesion.class.getName() + ".contexto";
    public static final String ATRIBUTO_INTROSPECCION = FiltroDeSesion.class.getName() + ".introspeccion";
    public static final String ENCABEZADO_CSRF = "X-App-Requested-By";
    public static final String VALOR_CSRF = "stockapp";

    private static final Set<String> SEGURAS = Set.of("GET", "HEAD", "OPTIONS");
    private static final Set<String> SIN_SESION = Set.of(
            "/auth/login", "/auth/recuperacion/solicitar", "/auth/recuperacion/restablecer", "/cliente/errores");
    private static final Set<String> PERMITIDAS_CON_PENDIENTES = Set.of(
            "/cuenta/clave", "/cuenta/terminos", "/cuenta/yo", "/auth/logout");

    private final PropiedadesGateway propiedades;
    private final ClienteIdentidad identidad;

    public FiltroDeSesion(PropiedadesGateway propiedades, ClienteIdentidad identidad) {
        this.propiedades = propiedades;
        this.identidad = identidad;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain cadena) {
        ServerHttpRequest peticion = exchange.getRequest();
        String ruta = peticion.getPath().value();
        // Correlación: se acepta el del cliente solo si tiene forma segura.
        String correlacion = peticion.getHeaders().getFirst("X-Correlation-Id");
        if (correlacion == null || !correlacion.matches("[A-Za-z0-9\\-_.]{1,100}")) {
            correlacion = UUID.randomUUID().toString();
        }
        final String idCorrelacion = correlacion;
        exchange.getResponse().getHeaders().set("X-Correlation-Id", idCorrelacion);

        if (!ruta.startsWith(propiedades.prefijoApi())) {
            return cadena.filter(exchange);
        }
        String resto = ruta.substring(propiedades.prefijoApi().length());
        String relativa = "/" + (resto.startsWith("v1/") ? resto.substring(3) : resto);

        // Los encabezados internos nunca los pone el cliente: se quitan y se vuelven a poner aquí.
        ServerHttpRequest limpia = peticion.mutate().headers(h -> {
            h.remove("X-Token-Interno");
            h.remove("X-Token-Servicio");
            h.set("X-Correlation-Id", idCorrelacion);
        }).build();
        ServerWebExchange intercambio = exchange.mutate().request(limpia).build();

        if (!versionAceptada(limpia)) {
            return Problemas.responder(intercambio, CodigoError.CLIENTE_DESACTUALIZADO);
        }
        if (!SEGURAS.contains(limpia.getMethod().name()) && !origenYEncabezadoValidos(limpia)) {
            return Problemas.responder(intercambio, CodigoError.PERMISO_DENEGADO, "Petición no permitida desde ese origen.", Map.of());
        }
        if (SIN_SESION.contains(relativa)) {
            return cadena.filter(intercambio);
        }
        HttpCookie cookie = limpia.getCookies().getFirst(propiedades.nombreCookie());
        if (cookie == null || cookie.getValue().isBlank()) {
            return Problemas.responder(intercambio, CodigoError.NO_AUTENTICADO);
        }
        String tokenSesion = cookie.getValue();
        String rutaRelativa = relativa;
        return identidad.introspeccionar(tokenSesion)
                .flatMap(i -> decidir(intercambio, cadena, i, rutaRelativa))
                .switchIfEmpty(Mono.defer(() -> {
                    borrarCookie(intercambio);
                    return Problemas.responder(intercambio, CodigoError.NO_AUTENTICADO);
                }))
                .onErrorResume(ErrorNegocio.class, e -> Problemas.responder(intercambio, e.codigo(), e.getMessage(), Map.of()));
    }

    private Mono<Void> decidir(ServerWebExchange intercambio, WebFilterChain cadena, ClienteIdentidad.Introspeccion i, String ruta) {
        if (!propiedades.tipoCuenta().equals(i.tipo())) {
            // Una cookie de la otra superficie no sirve aquí.
            return Problemas.responder(intercambio, CodigoError.NO_AUTENTICADO);
        }
        EstadoNegocio estado = null;
        if (i.negocioId() != null) {
            estado = estadoDe(i.estadoNegocio());
            if (!estado.permiteOperar()) {
                return Problemas.responder(intercambio, CodigoError.NEGOCIO_SUSPENDIDO,
                        CodigoError.NEGOCIO_SUSPENDIDO.mensaje(), Map.of("contacto", propiedades.contactoSoporte()));
            }
        }
        boolean pendiente = i.claveTemporal() || i.terminosPendientes();
        if (pendiente && !PERMITIDAS_CON_PENDIENTES.contains(ruta)) {
            return Problemas.responder(intercambio,
                    i.claveTemporal() ? CodigoError.CAMBIO_CONTRASENA_REQUERIDO : CodigoError.TERMINOS_PENDIENTES);
        }
        ContextoUsuario contexto = new ContextoUsuario(i.cuentaId(), TipoCuenta.valueOf(i.tipo()), i.negocioId(), i.membresiaId(),
                i.esDueno(), estado, i.permisos(), i.locales(), i.sesionId(), i.reautenticadaHasta());
        intercambio.getAttributes().put(ATRIBUTO_CONTEXTO, contexto);
        intercambio.getAttributes().put(ATRIBUTO_INTROSPECCION, i);
        return cadena.filter(intercambio);
    }

    private static EstadoNegocio estadoDe(String texto) {
        try {
            return EstadoNegocio.valueOf(texto);
        } catch (RuntimeException e) {
            return EstadoNegocio.ALTA_PENDIENTE;
        }
    }

    /** Exige un encabezado personalizado y, si el navegador envía Origin, que sea uno de los propios (defensa CSRF). */
    private boolean origenYEncabezadoValidos(ServerHttpRequest peticion) {
        if (!VALOR_CSRF.equals(peticion.getHeaders().getFirst(ENCABEZADO_CSRF))) {
            return false;
        }
        String origen = peticion.getHeaders().getOrigin();
        return origen == null || propiedades.origenesPermitidos().contains(origen);
    }

    /** Compara versiones de la forma 1.2.3; si el cliente no la envía, se deja pasar (herramientas internas). */
    private boolean versionAceptada(ServerHttpRequest peticion) {
        String minima = propiedades.versionMinima();
        String enviada = peticion.getHeaders().getFirst("X-App-Version");
        if (minima.isBlank() || enviada == null) {
            return true;
        }
        return comparar(enviada, minima) >= 0;
    }

    static int comparar(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? numero(x[i]) : 0;
            int q = i < y.length ? numero(y[i]) : 0;
            if (p != q) {
                return Integer.compare(p, q);
            }
        }
        return 0;
    }

    private static int numero(String texto) {
        try {
            return Integer.parseInt(texto.replaceAll("\\D.*$", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public void borrarCookie(ServerWebExchange intercambio) {
        intercambio.getResponse().addCookie(cookieVacia());
    }

    public ResponseCookie cookieVacia() {
        return ResponseCookie.from(propiedades.nombreCookie(), "").httpOnly(true).secure(propiedades.cookieSegura())
                .sameSite("Lax").path("/").maxAge(0).build();
    }

    static boolean esMetodoSeguro(HttpMethod metodo) {
        return SEGURAS.contains(metodo.name());
    }
}
