package ec.stockapp.identidadacceso.web;

import ec.stockapp.identidadacceso.cuenta.ServicioAutenticacion;
import ec.stockapp.identidadacceso.sesion.ServicioSesiones;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Optional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operaciones de la propia cuenta: sesiones, contraseña, términos y recorrido (RF-10, 42, 46, 49, 50). */
@RestController
// la misma cuenta se administra desde la PWA (negocios) y desde el panel (administradores)
@RequestMapping({"/api/v1/cuenta", "/admin/api/v1/cuenta"})
public class ControladorCuenta {

    public record CambiarClave(@NotBlank String claveActual, @NotBlank String claveNueva) {
    }

    private final ServicioSesiones sesiones;
    private final ServicioAutenticacion autenticacion;

    public ControladorCuenta(ServicioSesiones sesiones, ServicioAutenticacion autenticacion) {
        this.sesiones = sesiones;
        this.autenticacion = autenticacion;
    }

    private static ContextoUsuario yo() {
        return ContextoActual.requerido();
    }

    private static Optional<Long> sesionActual() {
        return Optional.ofNullable(yo().sesionId());
    }

    @GetMapping("/sesiones")
    public List<ServicioSesiones.SesionActiva> listar() {
        return sesiones.listar(yo().cuentaId(), sesionActual());
    }

    @DeleteMapping("/sesiones/{id}")
    public void cerrar(@PathVariable long id) {
        if (!sesiones.cerrarPorId(yo().cuentaId(), id)) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
    }

    @PostMapping("/sesiones/cerrar-otras")
    public void cerrarOtras() {
        sesiones.cerrarTodas(yo().cuentaId(), sesionActual());
    }

    @PostMapping("/clave")
    public void cambiarClave(@Valid @RequestBody CambiarClave p) {
        autenticacion.cambiarClave(yo().cuentaId(), p.claveActual(), p.claveNueva(), sesionActual());
    }

    @PostMapping("/terminos")
    public void aceptarTerminos() {
        autenticacion.aceptarTerminos(yo().cuentaId());
    }

    @PostMapping("/recorrido-visto")
    public void recorridoVisto() {
        autenticacion.marcarRecorridoVisto(yo().cuentaId());
    }
}
