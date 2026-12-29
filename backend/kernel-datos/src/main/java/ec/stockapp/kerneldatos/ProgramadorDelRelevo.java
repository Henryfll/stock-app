package ec.stockapp.kerneldatos;

import ec.stockapp.kerneldatos.outbox.RelevoDeBandeja;
import org.springframework.scheduling.annotation.Scheduled;

class ProgramadorDelRelevo {

    private final RelevoDeBandeja relevo;

    ProgramadorDelRelevo(RelevoDeBandeja relevo) {
        this.relevo = relevo;
    }

    @Scheduled(fixedDelayString = "${stockapp.outbox.intervalo-ms:1000}")
    void ejecutar() {
        relevo.publicarPendientes();
    }
}
