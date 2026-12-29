package ec.stockapp.kernelweb;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración del token interno: {@code stockapp.seguridad.token-interno.*}.
 *
 * @param habilitado     si es falso, el servicio no exige token interno (solo para pruebas)
 * @param clavePublica   PEM de la clave pública del gateway
 * @param emisor         emisor esperado del token
 * @param rutasPublicas  rutas que no exigen token de usuario (salud y las rutas públicas del servicio)
 * @param audienciaServicio nombre con el que este servicio recibe tokens de servicio en {@code /internal/**}
 */
@ConfigurationProperties("stockapp.seguridad.token-interno")
public record PropiedadesSeguridad(Boolean habilitado, String clavePublica, String emisor, List<String> rutasPublicas,
                                   String audienciaServicio) {

    public PropiedadesSeguridad {
        habilitado = habilitado == null || habilitado;
        emisor = emisor == null ? "gateway" : emisor;
        List<String> base = List.of("/actuator/health", "/actuator/health/**", "/actuator/info", "/internal/**");
        if (rutasPublicas != null) {
            base = java.util.stream.Stream.concat(base.stream(), rutasPublicas.stream()).toList();
        }
        rutasPublicas = base;
    }
}
