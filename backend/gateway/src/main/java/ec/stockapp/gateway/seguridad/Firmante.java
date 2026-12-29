package ec.stockapp.gateway.seguridad;

import ec.stockapp.gateway.PropiedadesGateway;
import ec.stockapp.kernel.seguridad.ClavesToken;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EmisorTokenInterno;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import java.security.interfaces.ECPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/** Firma el token interno de cada petición y los tokens de servicio hacia {@code /internal/**}. */
@Component
public class Firmante {

    private record Guardado(String token, long venceMs) {
    }

    private final EmisorTokenInterno usuario;
    private final EmisorTokenServicio servicio;
    private final Clock reloj;
    private final ConcurrentHashMap<String, AtomicReference<Guardado>> servicios = new ConcurrentHashMap<>();

    public Firmante(PropiedadesGateway propiedades, Clock reloj) {
        if (propiedades.clavePrivada() == null || propiedades.clavePrivada().isBlank()) {
            throw new IllegalStateException("Falta stockapp.gateway.clave-privada (GATEWAY_CLAVE_PRIVADA)");
        }
        ECPrivateKey clave = ClavesToken.leerPrivada(propiedades.clavePrivada());
        this.reloj = reloj;
        this.usuario = new EmisorTokenInterno(clave, reloj, Duration.ofSeconds(45), "gateway");
        this.servicio = new EmisorTokenServicio("gateway", clave, reloj, Duration.ofMinutes(2));
    }

    public String tokenInterno(ContextoUsuario contexto) {
        return usuario.emitir(contexto);
    }

    /** Token de servicio para una audiencia; se reutiliza hasta poco antes de vencer. */
    public String tokenServicio(String audiencia) {
        AtomicReference<Guardado> ref = servicios.computeIfAbsent(audiencia, a -> new AtomicReference<>());
        long ahora = reloj.millis();
        Guardado g = ref.get();
        if (g == null || g.venceMs() - ahora < 30_000) {
            g = new Guardado(servicio.emitir(audiencia, List.of("*")), ahora + 120_000);
            ref.set(g);
        }
        return g.token();
    }
}
