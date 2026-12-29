package ec.stockapp.kernelweb;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.VerificadorTokenServicio;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/** Protege {@code /internal/**}: solo acepta tokens de servicio con la audiencia de este servicio. */
public class FiltroTokenServicio extends OncePerRequestFilter {

    public static final String ENCABEZADO = "X-Token-Servicio";
    static final String ATRIBUTO = FiltroTokenServicio.class.getName() + ".llamada";

    private final VerificadorTokenServicio verificador;

    public FiltroTokenServicio(VerificadorTokenServicio verificador) {
        this.verificador = verificador;
    }

    /** La llamada ya verificada de esta petición; falla si el filtro no la aceptó. */
    public static VerificadorTokenServicio.Llamada llamada(HttpServletRequest peticion) {
        Object llamada = peticion.getAttribute(ATRIBUTO);
        if (llamada == null) {
            throw new ErrorNegocio(CodigoError.NO_AUTENTICADO);
        }
        return (VerificadorTokenServicio.Llamada) llamada;
    }

    /** Exige que la llamada de servicio tenga permitida la operación indicada. */
    public static void exigir(HttpServletRequest peticion, String operacion) {
        if (!llamada(peticion).permite(operacion)) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO);
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadena)
            throws ServletException, IOException {
        try {
            String token = request.getHeader(ENCABEZADO);
            if (token == null || token.isBlank()) {
                throw new ErrorNegocio(CodigoError.NO_AUTENTICADO);
            }
            request.setAttribute(ATRIBUTO, verificador.verificar(token));
        } catch (ErrorNegocio error) {
            response.setStatus(error.codigo().estadoHttp());
            response.setContentType("application/problem+json");
            response.getWriter().write("{\"title\":\"" + error.codigo().name() + "\",\"status\":"
                    + error.codigo().estadoHttp() + ",\"code\":\"" + error.codigo().name() + "\"}");
            return;
        }
        cadena.doFilter(request, response);
    }
}
