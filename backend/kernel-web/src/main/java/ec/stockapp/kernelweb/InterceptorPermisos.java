package ec.stockapp.kernelweb;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Aplica {@link RequierePermiso} antes de ejecutar el método del controlador. */
public class InterceptorPermisos implements HandlerInterceptor {

    private final java.time.Clock reloj;

    public InterceptorPermisos(java.time.Clock reloj) {
        this.reloj = reloj;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod metodo)) {
            return true;
        }
        if (tiene(metodo, SoloAdministrador.class)) {
            if (ContextoActual.requerido().tipo() != TipoCuenta.ADMINISTRADOR) {
                throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO);
            }
        }
        if (tiene(metodo, RequiereReautenticacion.class)) {
            ContextoUsuario actual = ContextoActual.requerido();
            if (!actual.reautenticadoEn(reloj.instant())) {
                throw new ErrorNegocio(CodigoError.REAUTENTICACION_REQUERIDA);
            }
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

    private static boolean tiene(HandlerMethod metodo, Class<? extends java.lang.annotation.Annotation> tipo) {
        return AnnotatedElementUtils.findMergedAnnotation(metodo.getMethod(), tipo) != null
                || AnnotatedElementUtils.findMergedAnnotation(metodo.getBeanType(), tipo) != null;
    }
}
