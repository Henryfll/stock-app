package ec.stockapp.inventarioventas.web;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.inventarioventas.alta.ServicioAltas;
import ec.stockapp.inventarioventas.referencias.ServicioReferencias;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernelweb.FiltroTokenServicio;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Solo para otros servicios, con token de servicio; nunca sale por el gateway. */
@RestController
@RequestMapping("/internal")
public class ControladorInterno {

    public record Alta(UUID altaId, long negocioId, String nombreLocal, boolean controlaLotes, List<String> categorias) {
    }

    public record PeticionExportacion(@jakarta.validation.constraints.Positive long negocioId) {
    }

    private final ServicioAltas altas;
    private final ServicioReferencias referencias;
    private final ec.stockapp.inventarioventas.exportacion.ServicioExportacion exportacion;

    public ControladorInterno(ServicioAltas altas, ServicioReferencias referencias, ec.stockapp.inventarioventas.exportacion.ServicioExportacion exportacion) {
        this.altas = altas;
        this.referencias = referencias;
        this.exportacion = exportacion;
    }

    /** Parte de inventario de la exportación del negocio (RF-45): un ZIP con un CSV por entidad. */
    @PostMapping(value = "/exportacion", produces = "application/zip")
    public byte[] exportar(@RequestBody @jakarta.validation.Valid PeticionExportacion p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "exportacion");
        return exportacion.generar(p.negocioId());
    }

    public record PeticionImpacto(@jakarta.validation.constraints.Positive long tarifaId) {
    }

    @PostMapping("/iva/impacto")
    public ServicioReferencias.ImpactoTarifa impactoIva(@RequestBody @jakarta.validation.Valid PeticionImpacto p, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "iva-impacto");
        return referencias.impacto(p.tarifaId());
    }

    @PostMapping("/altas")
    public ServicioAltas.Resultado alta(@RequestBody Alta a, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "altas");
        return altas.crear(new ServicioAltas.Alta(a.altaId(), a.negocioId(), a.nombreLocal(), a.controlaLotes(), a.categorias()));
    }

    /** Entrada de eventos; el consumidor de RabbitMQ llamará a esta misma lógica idempotente. */
    @PostMapping("/eventos")
    public Map<String, Object> evento(@RequestBody SobreEvento evento, HttpServletRequest req) {
        FiltroTokenServicio.exigir(req, "eventos");
        boolean aplicado = switch (evento.tipo()) {
            case TiposEvento.TARIFA_IVA_CAMBIADA, TiposEvento.TARIFA_IVA_REEMPLAZADA -> referencias.aplicarTarifa(evento);
            case TiposEvento.FORMA_PAGO_CAMBIADA -> referencias.aplicarFormaPago(evento);
            default -> throw new ErrorNegocio(CodigoError.VALIDACION, "Este servicio no consume el evento " + evento.tipo());
        };
        return Map.of("aplicado", aplicado);
    }
}
