package ec.stockapp.gateway;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración del gateway: {@code stockapp.gateway.*}. Hay un perfil por superficie (decisión 14): el del negocio
 * y el del administrador usan dominio, cookie y tipo de cuenta distintos.
 *
 * @param perfil            NEGOCIO o ADMIN
 * @param identidadUrl      dirección de identidad-acceso
 * @param clavePrivada      PEM de la clave que firma el token interno y el de servicio
 * @param cookieSegura      si es falso, la cookie no lleva Secure (solo desarrollo local sobre http)
 * @param versionMinima     versión mínima del cliente (BE-97); vacío desactiva la comprobación
 * @param origenesPermitidos orígenes CORS y de la comprobación anti-CSRF
 * @param prefijoApi       prefijo de la API de la superficie; por defecto /api/ (negocio) o /admin/api/ (administrador)
 * @param contactoSoporte   texto de contacto que se muestra a un negocio suspendido (el real viene de plataforma)
 */
@ConfigurationProperties("stockapp.gateway")
public record PropiedadesGateway(
        String perfil,
        String identidadUrl,
        String clavePrivada,
        Boolean cookieSegura,
        String versionMinima,
        List<String> origenesPermitidos,
        String contactoSoporte,
        String prefijoApi) {

    public PropiedadesGateway {
        perfil = perfil == null ? "NEGOCIO" : perfil;
        cookieSegura = cookieSegura == null || cookieSegura;
        origenesPermitidos = origenesPermitidos == null ? List.of() : List.copyOf(origenesPermitidos);
        versionMinima = versionMinima == null ? "" : versionMinima;
        contactoSoporte = contactoSoporte == null ? "soporte@stockapp.ec" : contactoSoporte;
        prefijoApi = prefijoApi == null || prefijoApi.isBlank() ? ("ADMIN".equalsIgnoreCase(perfil) ? "/admin/api/" : "/api/") : prefijoApi;
    }

    public boolean esAdmin() {
        return "ADMIN".equalsIgnoreCase(perfil);
    }

    public String tipoCuenta() {
        return esAdmin() ? "ADMINISTRADOR" : "NEGOCIO";
    }

    public String nombreCookie() {
        return esAdmin() ? "asid" : "sid";
    }
}
