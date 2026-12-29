package ec.stockapp.kernelweb;

import ec.stockapp.kernel.permisos.Permiso;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Exige que el usuario del token interno tenga todos los permisos indicados. La interfaz solo oculta opciones:
 * esta es la comprobación real (RNF-12).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequierePermiso {

    Permiso[] value();
}
