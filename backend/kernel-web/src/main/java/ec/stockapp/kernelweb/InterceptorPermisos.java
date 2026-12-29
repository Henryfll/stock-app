package ec.stockapp.kernelweb;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Aplica {@link RequierePermiso} antes de ejecutar el método del controlador. */
public class InterceptorPermisos implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod metodo)) {
            return true;
        }
        RequierePermiso anotacion = AnnotatedElementUtils.findMergedAnnotation(metodo.getMethod(), RequierePermiso.class);
        if (anotacion == null) {
            anotacion = AnnotatedElementUtils.findMergedAnnotation(metodo.getBeanType(), RequierePermiso.class);
        }
        if (anotacion == null) {
            return true;
        }
        ContextoUsuario contexto = ContextoActual.requerido();
        for (Permiso permiso : anotacion.value()) {
            if (!contexto.tiene(permiso)) {
                throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO);
            }
        }
        return true;
    }
}
