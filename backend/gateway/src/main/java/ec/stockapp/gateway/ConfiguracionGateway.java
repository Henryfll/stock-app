package ec.stockapp.gateway;

import ec.stockapp.kernel.tiempo.RelojApp;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(PropiedadesGateway.class)
public class ConfiguracionGateway {

    @Bean
    Clock reloj() {
        return RelojApp.utc();
    }
}
