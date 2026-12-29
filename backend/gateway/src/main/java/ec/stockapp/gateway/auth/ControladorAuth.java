package ec.stockapp.gateway.auth;

import ec.stockapp.gateway.PropiedadesGateway;
import ec.stockapp.gateway.seguridad.LimiteDeIntentos;
import ec.stockapp.gateway.sesion.ClienteIdentidad;
import ec.stockapp.gateway.sesion.FiltroDeSesion;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.net.InetSocketAddress;
import java.util.Map;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Endpoints que maneja el propio gateway porque poseen la cookie de sesión: ingreso, salida, recuperación de acceso
 * y datos de quien está dentro. La cookie nunca llega al navegador como texto legible: es HttpOnly.
 */
@RestController
@RequestMapping("${stockapp.gateway.prefijo-api:/api/}v1")
public class ControladorAuth {

    public record Ingreso(String correo, String clave, String codigo) {
    }

    public record Reautenticacion(String clave, String codigo) {
    }

    public record Recuperacion(String correo) {
    }

    public record Restablecer(String token, String claveNueva) {
    }

    private static final int INTENTOS_LOGIN_POR_MINUTO = 10;
    private static final int INTENTOS_RECUPERACION_POR_MINUTO = 5;

    private final ClienteIdentidad identidad;
    private final PropiedadesGateway propiedades;
    private final FiltroDeSesion filtro;
    private final LimiteDeIntentos limite;

    public ControladorAuth(ClienteIdentidad identidad, PropiedadesGateway propiedades, FiltroDeSesion filtro, LimiteDeIntentos limite) {
        this.identidad = identidad;
        this.propiedades = propiedades;
        this.filtro = filtro;
        this.limite = limite;
    }

    private static String ip(ServerWebExchange intercambio) {
        InetSocketAddress remota = intercambio.getRequest().getRemoteAddress();
        return remota == null ? "desconocida" : remota.getAddress().getHostAddress();
    }

    @PostMapping("/auth/login")
    public Mono<ResponseEntity<Map<String, Object>>> login(@RequestBody Ingreso cuerpo, ServerWebExchange intercambio) {
        if (cuerpo.correo() == null || cuerpo.correo().isBlank() || cuerpo.clave() == null || cuerpo.clave().isBlank()) {
            return Mono.error(new ErrorNegocio(CodigoError.VALIDACION, "Escribe tu correo y tu contraseña."));
        }
        if (!limite.permitir("login:" + ip(intercambio), INTENTOS_LOGIN_POR_MINUTO)) {
            return Mono.error(new ErrorNegocio(CodigoError.DEMASIADAS_PETICIONES));
        }
        String dispositivo = intercambio.getRequest().getHeaders().getFirst("User-Agent");
        return identidad.iniciarSesion(cuerpo.correo().trim(), cuerpo.clave(), cuerpo.codigo(), propiedades.tipoCuenta(), ip(intercambio), dispositivo)
                .map(r -> {
                    ResponseCookie cookie = ResponseCookie.from(propiedades.nombreCookie(), r.token()).httpOnly(true)
                            .secure(propiedades.cookieSegura()).sameSite("Lax").path("/").build();
                    return ResponseEntity.ok().header("Set-Cookie", cookie.toString())
                            .<Map<String, Object>>body(Map.of("claveTemporal", r.claveTemporal(),
                                    "terminosPendientes", r.terminosPendientes()));
                });
    }

    /** Solo el panel del administrador: confirma contraseña y TOTP para las acciones sensibles (AD-06). */
    @PostMapping("/auth/reautenticar")
    public Mono<Map<String, Object>> reautenticar(@RequestBody Reautenticacion cuerpo, ServerWebExchange intercambio) {
        if (!propiedades.esAdmin()) {
            return Mono.error(new ErrorNegocio(CodigoError.PERMISO_DENEGADO));
        }
        HttpCookie cookie = intercambio.getRequest().getCookies().getFirst(propiedades.nombreCookie());
        if (cookie == null) {
            return Mono.error(new ErrorNegocio(CodigoError.NO_AUTENTICADO));
        }
        if (cuerpo.clave() == null || cuerpo.clave().isBlank() || cuerpo.codigo() == null || cuerpo.codigo().isBlank()) {
            return Mono.error(new ErrorNegocio(CodigoError.VALIDACION, "Escribe tu contraseña y el código de tu aplicación."));
        }
        if (!limite.permitir("reautenticar:" + ip(intercambio), INTENTOS_LOGIN_POR_MINUTO)) {
            return Mono.error(new ErrorNegocio(CodigoError.DEMASIADAS_PETICIONES));
        }
        return identidad.reautenticar(cookie.getValue(), cuerpo.clave(), cuerpo.codigo(), ip(intercambio))
                .map(hasta -> Map.<String, Object>of("reautenticadaHasta", hasta));
    }

    @PostMapping("/auth/logout")
    public Mono<ResponseEntity<Void>> logout(ServerWebExchange intercambio) {
        HttpCookie cookie = intercambio.getRequest().getCookies().getFirst(propiedades.nombreCookie());
        Mono<Void> cierre = cookie == null ? Mono.empty() : identidad.cerrarSesion(cookie.getValue());
        return cierre.then(Mono.fromSupplier(() -> ResponseEntity.noContent()
                .header("Set-Cookie", filtro.cookieVacia().toString()).<Void>build()));
    }

    /** Responde igual exista o no el correo (RF-54). */
    @PostMapping("/auth/recuperacion/solicitar")
    public Mono<ResponseEntity<Void>> solicitar(@RequestBody Recuperacion cuerpo, ServerWebExchange intercambio) {
        if (!limite.permitir("recuperacion:" + ip(intercambio), INTENTOS_RECUPERACION_POR_MINUTO)) {
            return Mono.error(new ErrorNegocio(CodigoError.DEMASIADAS_PETICIONES));
        }
        if (cuerpo.correo() == null || cuerpo.correo().isBlank()) {
            return Mono.error(new ErrorNegocio(CodigoError.VALIDACION, "Escribe tu correo."));
        }
        return identidad.solicitarRecuperacion(cuerpo.correo().trim())
                .then(Mono.fromSupplier(() -> ResponseEntity.status(HttpStatus.ACCEPTED).<Void>build()));
    }

    @PostMapping("/auth/recuperacion/restablecer")
    public Mono<ResponseEntity<Void>> restablecer(@RequestBody Restablecer cuerpo, ServerWebExchange intercambio) {
        if (!limite.permitir("restablecer:" + ip(intercambio), INTENTOS_RECUPERACION_POR_MINUTO)) {
            return Mono.error(new ErrorNegocio(CodigoError.DEMASIADAS_PETICIONES));
        }
        return identidad.restablecer(cuerpo.token(), cuerpo.claveNueva())
                .then(Mono.fromSupplier(() -> ResponseEntity.noContent().<Void>build()));
    }

    /** Quién soy y qué puedo hacer: lo que la interfaz usa para mostrar u ocultar opciones. */
    @GetMapping("/cuenta/yo")
    public Mono<ClienteIdentidad.Introspeccion> yo(ServerWebExchange intercambio) {
        ClienteIdentidad.Introspeccion i = intercambio.getAttribute(FiltroDeSesion.ATRIBUTO_INTROSPECCION);
        return i == null ? Mono.error(new ErrorNegocio(CodigoError.NO_AUTENTICADO)) : Mono.just(i);
    }
}
