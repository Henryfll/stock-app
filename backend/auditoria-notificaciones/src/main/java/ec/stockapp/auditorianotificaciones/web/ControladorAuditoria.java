package ec.stockapp.auditorianotificaciones.web;

import ec.stockapp.auditorianotificaciones.registro.ServicioRegistro;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernelweb.RequierePermiso;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Registro de acciones del negocio (RF-43): solo lo ve quien tiene el permiso reservado del Dueño. */
@RestController
@RequestMapping("/api/v1/auditoria")
public class ControladorAuditoria {

    private final ServicioRegistro registro;

    public ControladorAuditoria(ServicioRegistro registro) {
        this.registro = registro;
    }

    @GetMapping("/acciones")
    @RequierePermiso(Permiso.VER_REGISTRO_DE_ACCIONES)
    public List<ServicioRegistro.Accion> acciones(
            @RequestParam(required = false) Instant desde, @RequestParam(required = false) Instant hasta,
            @RequestParam(required = false) Long actor, @RequestParam(required = false) String accion,
            @RequestParam(defaultValue = "50") int limite, @RequestParam(defaultValue = "0") int desplazamiento) {
        // el negocio sale siempre del token interno, nunca de la petición
        return registro.consultar(ContextoActual.negocioIdRequerido(), desde, hasta, actor, accion, limite, desplazamiento);
    }
}
