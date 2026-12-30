package ec.stockapp.plataforma.web;

import ec.stockapp.plataforma.negocio.ServicioDueno;
import ec.stockapp.plataforma.negocio.ServicioDueno.Aviso;
import ec.stockapp.plataforma.negocio.ServicioDueno.SolicitudBaja;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Aviso de la factura (RF-37) y solicitud de baja (RF-45): solo el dueño. */
@RestController
@RequestMapping("/api/v1")
public class ControladorDueno {

    public record MotivoBaja(@NotBlank String motivo) {
    }

    private final ServicioDueno servicio;

    public ControladorDueno(ServicioDueno servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/avisos/factura")
    public Aviso aviso() {
        return servicio.aviso();
    }

    @PostMapping("/avisos/factura/aceptar")
    public Aviso aceptar() {
        return servicio.aceptarAviso();
    }

    @PostMapping("/baja/solicitud")
    public SolicitudBaja solicitar(@RequestBody @Valid MotivoBaja p) {
        return servicio.solicitarBaja(p.motivo());
    }

    @GetMapping("/baja/solicitud")
    public SolicitudBaja actual() {
        return servicio.solicitudActual();
    }

    @DeleteMapping("/baja/solicitud")
    public SolicitudBaja cancelar() {
        return servicio.cancelarBaja();
    }
}
