package ec.stockapp.auditorianotificaciones.web;

import ec.stockapp.auditorianotificaciones.correo.ColaDeCorreos;
import ec.stockapp.auditorianotificaciones.registro.ServicioRegistro;
import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernelweb.FiltroTokenServicio;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Entrada de eventos. El consumidor de RabbitMQ llamará a esta misma lógica; mientras tanto el puente HTTP permite
 * entregar eventos con token de servicio. Es idempotente: un evento repetido responde {@code aplicado:false}.
 */
@RestController
@RequestMapping("/internal")
public class ControladorInterno {

    private final ServicioRegistro registro;
    private final ColaDeCorreos correos;

    public ControladorInterno(ServicioRegistro registro, ColaDeCorreos correos) {
        this.registro = registro;
        this.correos = correos;
    }

    @PostMapping("/eventos")
    public Map<String, Object> evento(@RequestBody SobreEvento evento, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "eventos");
        boolean aplicado = switch (evento.tipo()) {
            case TiposEvento.ACCION_REGISTRADA -> registro.registrarAccion(evento);
            case TiposEvento.ACCION_ADMIN_REGISTRADA -> registro.registrarAccionAdmin(evento);
            case TiposEvento.CORREO_SOLICITADO -> correos.encolar(evento);
            default -> throw new ErrorNegocio(CodigoError.VALIDACION, "Este servicio no consume el evento " + evento.tipo());
        };
        return Map.of("aplicado", aplicado);
    }
}
