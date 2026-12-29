package ec.stockapp.auditorianotificaciones.correo;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "stockapp.correo.envio-automatico", havingValue = "true", matchIfMissing = true)
class ProgramadorDeCorreos {

    private final ColaDeCorreos cola;

    ProgramadorDeCorreos(ColaDeCorreos cola) {
        this.cola = cola;
    }

    @Scheduled(fixedDelayString = "${stockapp.correo.intervalo-ms:5000}")
    void ejecutar() {
        cola.enviarPendientes(50);
    }
}
