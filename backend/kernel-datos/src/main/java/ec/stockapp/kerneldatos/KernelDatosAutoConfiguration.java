package ec.stockapp.kerneldatos;

import ec.stockapp.kerneldatos.consumo.ConsumidorIdempotente;
import ec.stockapp.kerneldatos.outbox.BandejaDeSalida;
import ec.stockapp.kerneldatos.outbox.PublicadorDeEventos;
import ec.stockapp.kerneldatos.outbox.RelevoDeBandeja;
import ec.stockapp.kerneldatos.tenant.ResolvedorDeNegocio;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfiguration
@org.springframework.boot.context.properties.EnableConfigurationProperties(ec.stockapp.kerneldatos.outbox.PropiedadesPuente.class)
public class KernelDatosAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    ResolvedorDeNegocio resolvedorDeNegocio() {
        return new ResolvedorDeNegocio();
    }

    @Bean
    @ConditionalOnMissingBean
    BandejaDeSalida bandejaDeSalida(JdbcClient jdbc) {
        return new BandejaDeSalida(jdbc);
    }

    @Bean
    @ConditionalOnMissingBean
    ConsumidorIdempotente consumidorIdempotente(JdbcClient jdbc) {
        return new ConsumidorIdempotente(jdbc);
    }

    /** Solo si hay clave configurada: sin ella (y sin otro publicador) la bandeja acumula los eventos. */
    @Bean
    @ConditionalOnMissingBean(PublicadorDeEventos.class)
    @org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("!'${stockapp.eventos.puente.clave-privada:}'.isEmpty()")
    PublicadorDeEventos publicadorPuenteHttp(ec.stockapp.kerneldatos.outbox.PropiedadesPuente propiedades, tools.jackson.databind.json.JsonMapper json,
            java.time.Clock reloj) {
        var emisor = new ec.stockapp.kernel.seguridad.EmisorTokenServicio(propiedades.origen(),
                ec.stockapp.kernel.seguridad.ClavesToken.leerPrivada(propiedades.clavePrivada()), reloj, java.time.Duration.ofMinutes(2));
        return new ec.stockapp.kerneldatos.outbox.PublicadorPuenteHttp(propiedades, emisor, json);
    }

    @Bean
    @ConditionalOnBean(PublicadorDeEventos.class)
    @ConditionalOnMissingBean
    RelevoDeBandeja relevoDeBandeja(JdbcClient jdbc, PlatformTransactionManager gestor, PublicadorDeEventos publicador,
            @org.springframework.beans.factory.annotation.Value("${stockapp.outbox.tamano-lote:100}") int tamanoLote) {
        return new RelevoDeBandeja(jdbc, new TransactionTemplate(gestor), publicador, tamanoLote);
    }

    /** Programa el relevo con {@code @Scheduled}; se desactiva con {@code stockapp.outbox.relevo-automatico=false}. */
    @Bean
    @ConditionalOnBean(RelevoDeBandeja.class)
    @ConditionalOnProperty(name = "stockapp.outbox.relevo-automatico", havingValue = "true", matchIfMissing = true)
    ProgramadorDelRelevo programadorDelRelevo(RelevoDeBandeja relevo) {
        return new ProgramadorDelRelevo(relevo);
    }

    /** Métricas de la bandeja, solo si Micrometer está en el servicio. */
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnClass(name = "io.micrometer.core.instrument.MeterRegistry")
    @ConditionalOnMissingBean
    ec.stockapp.kerneldatos.metricas.MetricasDeBandeja metricasDeBandeja(JdbcClient jdbc, org.springframework.beans.factory.ObjectProvider<java.time.Clock> reloj) {
        return new ec.stockapp.kerneldatos.metricas.MetricasDeBandeja(jdbc, reloj.getIfAvailable(java.time.Clock::systemUTC));
    }
}
