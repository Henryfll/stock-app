package ec.stockapp.identidadacceso.web;

import ec.stockapp.identidadacceso.administradores.ServicioAdministradores;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernelweb.RequiereReautenticacion;
import ec.stockapp.kernelweb.SoloAdministrador;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Superficie del administrador (AD-04): ver las cuentas y restablecer el acceso del otro. */
@RestController
@RequestMapping("/admin/api/v1/administradores")
@SoloAdministrador
public class ControladorAdministradores {

    private final ServicioAdministradores administradores;

    public ControladorAdministradores(ServicioAdministradores administradores) {
        this.administradores = administradores;
    }

    @GetMapping
    public List<ServicioAdministradores.Administrador> listar() {
        return administradores.listar();
    }

    @PostMapping("/{id}/restablecer")
    @RequiereReautenticacion
    public ServicioAdministradores.AdministradorNuevo restablecer(@PathVariable long id) {
        return administradores.restablecer(id, ContextoActual.requerido().cuentaId());
    }
}
