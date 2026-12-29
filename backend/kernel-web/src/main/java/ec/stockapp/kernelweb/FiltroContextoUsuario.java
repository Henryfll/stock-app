package ec.stockapp.kernelweb;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import ec.stockapp.kernel.seguridad.VerificadorTokenInterno;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Verifica el token interno firmado por el gateway y fija el contexto del usuario durante la petición.
 * Un servicio nunca confía en un encabezado sin firma. Defensa en profundidad: también rechaza los negocios
 * que no estén activos aunque la petición haya pasado por el gateway.
 */
public class FiltroContextoUsuario extends OncePerRequestFilter {

    public static final String ENCABEZADO = "X-Token-Interno";

    private final VerificadorTokenInterno verificador;
    private final List<String> rutasPublicas;
    private final AntPathMatcher comparador = new AntPathMatcher();

    public FiltroContextoUsuario(VerificadorTokenInterno verificador, List<String> rutasPublicas) {
        this.verificador = verificador;
        this.rutasPublicas = List.copyOf(rutasPublicas);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getRequestURI();
        return rutasPublicas.stream().anyMatch(patron -> comparador.match(patron, ruta));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadena)
            throws ServletException, IOException {
        ContextoUsuario contexto;
        try {
            String token = request.getHeader(ENCABEZADO);
            if (token == null || token.isBlank()) {
                throw new ErrorNegocio(CodigoError.NO_AUTENTICADO);
            }
            contexto = verificador.verificar(token);
            if (contexto.tipo() == TipoCuenta.NEGOCIO
                    && (contexto.estadoNegocio() == null || !contexto.estadoNegocio().permiteOperar())) {
                throw new ErrorNegocio(CodigoError.NEGOCIO_SUSPENDIDO);
            }
        } catch (ErrorNegocio error) {
            escribirProblema(response, error);
            return;
        }
        try (var alcance = ContextoActual.usar(contexto)) {
            cadena.doFilter(request, response);
        }
    }

    private static void escribirProblema(HttpServletResponse respuesta, ErrorNegocio error) throws IOException {
        respuesta.setStatus(error.codigo().estadoHttp());
        respuesta.setContentType("application/problem+json");
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String cuerpo = "{\"type\":\"about:blank\",\"title\":\"" + error.codigo().name() + "\",\"status\":"
                + error.codigo().estadoHttp() + ",\"detail\":\"" + escapar(error.getMessage()) + "\",\"code\":\""
                + error.codigo().name() + "\",\"correlationId\":\"" + escapar(String.valueOf(MDC.get(FiltroCorrelacion.CLAVE_MDC))) + "\"}";
        respuesta.getWriter().write(cuerpo);
    }

    private static String escapar(String texto) {
        return texto.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }
}
