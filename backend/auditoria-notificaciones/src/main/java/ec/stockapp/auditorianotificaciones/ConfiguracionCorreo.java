package ec.stockapp.auditorianotificaciones;

import ec.stockapp.auditorianotificaciones.correo.EnviadorCorreo;
import ec.stockapp.auditorianotificaciones.correo.EnviadorEnLog;
import ec.stockapp.auditorianotificaciones.correo.EnviadorSmtp;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
class ConfiguracionCorreo {

    @Bean
    @ConditionalOnMissingBean
    EnviadorCorreo enviadorCorreo(@Value("${stockapp.correo.modo:smtp}") String modo, @Value("${stockapp.correo.remitente}") String remitente,
            ObjectProvider<JavaMailSender> sender) {
        if ("registro".equalsIgnoreCase(modo) || sender.getIfAvailable() == null) {
            return new EnviadorEnLog();
        }
        return new EnviadorSmtp(sender.getObject(), remitente);
    }

    @Bean
    @ConditionalOnMissingBean
    TransactionTemplate plantillaTransaccional(PlatformTransactionManager gestor) {
        return new TransactionTemplate(gestor);
    }
}
