package ec.stockapp.kernelweb;

import ec.stockapp.kernel.seguridad.ClavesToken;
import ec.stockapp.kernel.seguridad.VerificadorTokenInterno;
import ec.stockapp.kernel.seguridad.VerificadorTokenServicio;
import ec.stockapp.kernel.tiempo.RelojApp;
import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@AutoConfiguration
@EnableConfigurationProperties(PropiedadesSeguridad.class)
public class KernelWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock relojDeLaAplicacion() {
        return RelojApp.utc();
    }

    @Bean
    FilterRegistrationBean<FiltroCorrelacion> filtroCorrelacion() {
        FilterRegistrationBean<FiltroCorrelacion> registro = new FilterRegistrationBean<>(new FiltroCorrelacion());
        registro.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registro;
    }

    @Bean
    @ConditionalOnProperty(name = "stockapp.seguridad.token-interno.habilitado", havingValue = "true", matchIfMissing = true)
    VerificadorTokenInterno verificadorTokenInterno(PropiedadesSeguridad propiedades, Clock reloj) {
        if (!StringUtils.hasText(propiedades.clavePublica())) {
            throw new IllegalStateException(
                    "Falta stockapp.seguridad.token-interno.clave-publica (PEM de la clave pública del gateway)");
        }
        return new VerificadorTokenInterno(ClavesToken.leerPublica(propiedades.clavePublica()), reloj, propiedades.emisor());
    }

    @Bean
    @ConditionalOnProperty(name = "stockapp.seguridad.token-interno.habilitado", havingValue = "true", matchIfMissing = true)
    FilterRegistrationBean<FiltroContextoUsuario> filtroContextoUsuario(
            VerificadorTokenInterno verificador, PropiedadesSeguridad propiedades) {
        FilterRegistrationBean<FiltroContextoUsuario> registro =
                new FilterRegistrationBean<>(new FiltroContextoUsuario(verificador, propiedades.rutasPublicas()));
        registro.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registro;
    }

    @Bean
    @ConditionalOnProperty(name = "stockapp.seguridad.token-interno.audiencia-servicio")
    FilterRegistrationBean<FiltroTokenServicio> filtroTokenServicio(PropiedadesSeguridad propiedades, Clock reloj) {
        java.security.interfaces.ECPublicKey gateway = ClavesToken.leerPublica(propiedades.clavePublica());
        java.util.Map<String, java.security.interfaces.ECPublicKey> otros = new java.util.HashMap<>();
        propiedades.clavesServicio().forEach((origen, pem) -> {
            if (StringUtils.hasText(pem)) { // sin clave configurada, ese origen simplemente no puede llamar
                otros.put(origen, ClavesToken.leerPublica(pem));
            }
        });
        VerificadorTokenServicio verificador = new VerificadorTokenServicio(
                origen -> "gateway".equals(origen) ? gateway : otros.get(origen), reloj, propiedades.audienciaServicio());
        FilterRegistrationBean<FiltroTokenServicio> registro = new FilterRegistrationBean<>(new FiltroTokenServicio(verificador));
        registro.setOrder(Ordered.HIGHEST_PRECEDENCE + 5);
        return registro;
    }

    @Bean
    WebMvcConfigurer configuradorDePermisos(Clock reloj) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registro) {
                registro.addInterceptor(new InterceptorPermisos(reloj));
            }
        };
    }

    @Bean
    ManejadorErrores manejadorErrores() {
        return new ManejadorErrores();
    }
}
