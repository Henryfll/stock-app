package ec.stockapp.plataforma;

import ec.stockapp.kernel.seguridad.ClavesToken;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import ec.stockapp.plataforma.integracion.ClienteIdentidad;
import ec.stockapp.plataforma.integracion.ClienteIdentidadHttp;
import ec.stockapp.plataforma.integracion.ClienteInventario;
import ec.stockapp.plataforma.integracion.ClienteInventarioHttp;
import ec.stockapp.plataforma.integracion.SinInventario;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Configuration
class ConfiguracionPlataforma {

    @Bean
    @ConditionalOnMissingBean
    TransactionTemplate plantillaTransaccional(PlatformTransactionManager gestor) {
        return new TransactionTemplate(gestor);
    }

    /** Plataforma firma sus llamadas con su propia clave; identidad tiene registrada la pública (claves-servicio.plataforma). */
    @Bean
    @ConditionalOnMissingBean
    ClienteIdentidad clienteIdentidad(@Value("${stockapp.integracion.identidad-url}") String url,
            @Value("${stockapp.integracion.clave-privada:}") String clavePrivada, Clock reloj) {
        if (!StringUtils.hasText(clavePrivada)) {
            throw new IllegalStateException("Falta stockapp.integracion.clave-privada (PEM de la clave con la que plataforma firma sus llamadas)");
        }
        return new ClienteIdentidadHttp(url, new EmisorTokenServicio("plataforma", ClavesToken.leerPrivada(clavePrivada), reloj, Duration.ofMinutes(2)));
    }

    /** Con {@code stockapp.integracion.inventario-url} el paso 3 del alta crea el primer local; sin ella, se omite. */
    @Bean
    @ConditionalOnMissingBean
    ClienteInventario clienteInventario(@Value("${stockapp.integracion.inventario-url:}") String url,
            @Value("${stockapp.integracion.clave-privada:}") String clavePrivada, Clock reloj) {
        if (!StringUtils.hasText(url)) {
            return new SinInventario();
        }
        return new ClienteInventarioHttp(url, new EmisorTokenServicio("plataforma", ClavesToken.leerPrivada(clavePrivada), reloj, Duration.ofMinutes(2)));
    }
}
