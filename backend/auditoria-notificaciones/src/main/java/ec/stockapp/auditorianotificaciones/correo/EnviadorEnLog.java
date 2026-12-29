package ec.stockapp.auditorianotificaciones.correo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Solo para desarrollo sin servidor de correo: no registra el cuerpo, que puede llevar enlaces con secretos. */
public class EnviadorEnLog implements EnviadorCorreo {

    private static final Logger LOG = LoggerFactory.getLogger(EnviadorEnLog.class);

    @Override
    public void enviar(String destinatario, String asunto, String cuerpo) {
        LOG.info("Correo simulado a {}: {}", destinatario, asunto);
    }
}
