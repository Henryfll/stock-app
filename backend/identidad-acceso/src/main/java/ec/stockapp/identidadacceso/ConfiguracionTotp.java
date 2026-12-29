package ec.stockapp.identidadacceso;

import ec.stockapp.kernel.seguridad.CifradoSecretos;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class ConfiguracionTotp {

    /** La clave viene del gestor de secretos. Sin ella no hay administradores, pero los negocios operan igual. */
    @Bean
    @ConditionalOnExpression("!'${stockapp.totp.clave-cifrado:}'.isBlank()")
    CifradoSecretos cifradoSecretos(@Value("${stockapp.totp.clave-cifrado}") String clave) {
        return new CifradoSecretos(clave);
    }
}
