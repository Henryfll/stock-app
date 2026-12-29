package ec.stockapp.identidadacceso.web;

import ec.stockapp.identidadacceso.equipo.ServicioEquipo;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernelweb.RequierePermiso;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Equipo, roles y dueños (RF-03 a 12). Los permisos de equipo, roles y dueños están reservados al Dueño. */
@RestController
@RequestMapping("/api/v1")
public class ControladorEquipo {

    public record NuevoEmpleado(@NotBlank String nombre, @NotBlank @Email String correo, String telefono,
            @Positive long rolId, @NotNull Set<Long> locales) {
    }

    public record CambioEmpleado(Long rolId, Set<Long> locales, Boolean activa) {
    }

    public record CambioCorreo(@NotBlank @Email String correo) {
    }

    public record NuevoRol(@NotBlank String nombre, @NotNull Set<String> permisos) {
    }

    public record CambioRol(String nombre, Set<String> permisos, Boolean activo) {
    }

    public record QuitarDueno(@Positive long rolNuevoId) {
    }

    private final ServicioEquipo equipo;

    public ControladorEquipo(ServicioEquipo equipo) {
        this.equipo = equipo;
    }

    @GetMapping("/equipo")
    @RequierePermiso(Permiso.ADMINISTRAR_EQUIPO)
    public List<ServicioEquipo.MiembroEquipo> listar() {
        return equipo.listarEquipo();
    }

    @PostMapping("/equipo")
    @RequierePermiso(Permiso.ADMINISTRAR_EQUIPO)
    public ServicioEquipo.EmpleadoCreado crear(@Valid @RequestBody NuevoEmpleado p) {
        return equipo.crearEmpleado(p.correo(), p.nombre(), p.telefono(), p.rolId(), p.locales());
    }

    @PatchMapping("/equipo/{membresiaId}")
    @RequierePermiso(Permiso.ADMINISTRAR_EQUIPO)
    public void actualizar(@PathVariable long membresiaId, @RequestBody CambioEmpleado p) {
        equipo.actualizarEmpleado(membresiaId, Optional.ofNullable(p.rolId()), Optional.ofNullable(p.locales()),
                Optional.ofNullable(p.activa()));
    }

    @PostMapping("/equipo/{membresiaId}/restablecer-clave")
    @RequierePermiso(Permiso.ADMINISTRAR_EQUIPO)
    public Map<String, String> restablecerClave(@PathVariable long membresiaId) {
        return Map.of("claveTemporal", equipo.restablecerClave(membresiaId));
    }

    @PostMapping("/equipo/{membresiaId}/correo")
    @RequierePermiso(Permiso.ADMINISTRAR_EQUIPO)
    public void cambiarCorreo(@PathVariable long membresiaId, @Valid @RequestBody CambioCorreo p) {
        equipo.cambiarCorreo(membresiaId, p.correo());
    }

    @GetMapping("/roles")
    @RequierePermiso(Permiso.ADMINISTRAR_ROLES)
    public List<ServicioEquipo.RolVista> roles() {
        return equipo.listarRoles();
    }

    @PostMapping("/roles")
    @RequierePermiso(Permiso.ADMINISTRAR_ROLES)
    public Map<String, Long> crearRol(@Valid @RequestBody NuevoRol p) {
        return Map.of("id", equipo.crearRol(p.nombre(), p.permisos()));
    }

    @PatchMapping("/roles/{id}")
    @RequierePermiso(Permiso.ADMINISTRAR_ROLES)
    public void actualizarRol(@PathVariable long id, @RequestBody CambioRol p) {
        equipo.actualizarRol(id, Optional.ofNullable(p.nombre()), Optional.ofNullable(p.permisos()), Optional.ofNullable(p.activo()));
    }

    @PostMapping("/duenos/{membresiaId}")
    @RequierePermiso(Permiso.ADMINISTRAR_DUENOS)
    public void nombrarDueno(@PathVariable long membresiaId) {
        equipo.nombrarDueno(membresiaId);
    }

    @PostMapping("/duenos/{membresiaId}/quitar")
    @RequierePermiso(Permiso.ADMINISTRAR_DUENOS)
    public void quitarDueno(@PathVariable long membresiaId, @Valid @RequestBody QuitarDueno p) {
        equipo.quitarDueno(membresiaId, p.rolNuevoId());
    }

    @GetMapping("/ingresos")
    @RequierePermiso(Permiso.VER_REGISTRO_DE_INGRESOS)
    public List<ServicioEquipo.Ingreso> ingresos(@RequestParam(defaultValue = "50") int limite,
            @RequestParam(defaultValue = "0") int desde) {
        return equipo.registroDeIngresos(limite, desde);
    }
}
