package ec.stockapp.kernelweb;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.ErrorResponse;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;

/** Convierte los errores en {@code application/problem+json} (RFC 9457) con un código estable. */
@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadorErrores.class);

    @ExceptionHandler(ErrorNegocio.class)
    ResponseEntity<ProblemDetail> alManejarErrorNegocio(ErrorNegocio error) {
        ProblemDetail problema = problema(error.codigo(), error.getMessage());
        error.datos().forEach(problema::setProperty);
        return respuesta(problema);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> alManejarValidacion(MethodArgumentNotValidException error) {
        ProblemDetail problema = problema(CodigoError.VALIDACION, CodigoError.VALIDACION.mensaje());
        List<java.util.Map<String, String>> campos = error.getBindingResult().getFieldErrors().stream()
                .map(f -> java.util.Map.of("campo", f.getField(), "mensaje", String.valueOf(f.getDefaultMessage())))
                .toList();
        problema.setProperty("errores", campos);
        return respuesta(problema);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> alManejarCuerpoIlegible(HttpMessageNotReadableException error) {
        return respuesta(problema(CodigoError.VALIDACION, "No pudimos leer los datos enviados."));
    }

    /** Rutas inexistentes, métodos y tipos de contenido no admitidos: errores del cliente, no del servidor. */
    @ExceptionHandler({org.springframework.web.servlet.resource.NoResourceFoundException.class,
            org.springframework.web.HttpRequestMethodNotSupportedException.class,
            org.springframework.web.HttpMediaTypeNotSupportedException.class,
            org.springframework.web.HttpMediaTypeNotAcceptableException.class})
    ResponseEntity<ProblemDetail> alManejarSolicitudNoAdmitida(Exception error) {
        HttpStatusCode estado = ((ErrorResponse) error).getStatusCode();
        ProblemDetail problema = problema(estado.value() == 404 ? CodigoError.NO_ENCONTRADO : CodigoError.VALIDACION,
                estado.value() == 404 ? CodigoError.NO_ENCONTRADO.mensaje() : "La petición no se puede atender así.");
        problema.setStatus(estado.value());
        return respuesta(problema);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    ResponseEntity<ProblemDetail> alManejarParametroInvalido(Exception error) {
        return respuesta(problema(CodigoError.VALIDACION, "Hay un dato de la dirección que no es válido."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> alManejarInesperado(Exception error) {
        LOG.error("Error inesperado", error);
        return respuesta(problema(CodigoError.ERROR_INTERNO, CodigoError.ERROR_INTERNO.mensaje()));
    }

    private static ProblemDetail problema(CodigoError codigo, String detalle) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(codigo.estadoHttp()), detalle);
        problema.setTitle(codigo.name());
        problema.setProperty("code", codigo.name());
        String correlacion = MDC.get(FiltroCorrelacion.CLAVE_MDC);
        if (correlacion != null) {
            problema.setProperty("correlationId", correlacion);
        }
        return problema;
    }

    private static ResponseEntity<ProblemDetail> respuesta(ProblemDetail problema) {
        HttpHeaders encabezados = new HttpHeaders();
        encabezados.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return new ResponseEntity<>(problema, encabezados, HttpStatus.valueOf(problema.getStatus()));
    }
}
