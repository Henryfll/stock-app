package ec.stockapp.kernelweb;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/** Propaga el identificador de correlación en logs, respuestas y llamadas (BE-95). */
public class FiltroCorrelacion extends OncePerRequestFilter {

    public static final String ENCABEZADO = "X-Correlation-Id";
    public static final String CLAVE_MDC = "correlationId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadena)
            throws ServletException, IOException {
        String id = request.getHeader(ENCABEZADO);
        if (id == null || id.isBlank() || id.length() > 100 || !id.matches("[A-Za-z0-9\\-_.]+")) {
            id = UUID.randomUUID().toString();
        }
        MDC.put(CLAVE_MDC, id);
        response.setHeader(ENCABEZADO, id);
        try {
            cadena.doFilter(request, response);
        } finally {
            MDC.remove(CLAVE_MDC);
        }
    }
}
