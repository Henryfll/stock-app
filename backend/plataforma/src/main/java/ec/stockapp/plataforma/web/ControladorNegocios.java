package ec.stockapp.plataforma.web;

import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernelweb.RequiereReautenticacion;
import ec.stockapp.kernelweb.SoloAdministrador;
import ec.stockapp.plataforma.negocio.ServicioAlta;
import ec.stockapp.plataforma.negocio.ServicioNegocios;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Negocios, alta y ciclo de vida desde el panel del administrador (AD-20 a AD-26). */
@RestController
@RequestMapping("/admin/api/v1")
@SoloAdministrador
public class ControladorNegocios {

    public record AltaPeticion(@NotBlank String ruc, @NotBlank String razonSocial, @NotBlank String nombreComercial,
            @NotBlank String tipoContribuyente, @NotBlank String regimen, @Positive long tipoNegocioId, String nombrePrimerLocal,
            @NotBlank String duenoCorreo, @NotBlank String duenoNombre, String duenoTelefono) {
    }

    public record MotivoPeticion(@NotBlank String motivo) {
    }

    public record BajaPeticion(@NotBlank String motivo, @NotBlank String confirmacionRuc) {
    }

    public record CorreccionPeticion(String ruc, String razonSocial, String tipoContribuyente, @NotBlank String verificado, @NotBlank String motivo) {
    }

    public record ReemplazoPeticion(long membresiaId, @NotBlank String nombre, @NotBlank String correo, String telefono, @NotBlank String verificado, String documentoTraspaso,
            @NotBlank String motivo) {
    }

    public record RecuperacionPeticion(long membresiaId, String correoNuevo, @NotBlank String verificado, @NotBlank String motivo) {
    }

    private final ServicioNegocios negocios;
    private final ServicioAlta alta;
    private final ec.stockapp.plataforma.negocio.ServicioCorrecciones correcciones;
    private final ec.stockapp.plataforma.negocio.ServicioReemplazoDueno reemplazoDueno;
    private final ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso recuperacion;

    public ControladorNegocios(ServicioNegocios negocios, ServicioAlta alta, ec.stockapp.plataforma.negocio.ServicioCorrecciones correcciones,
            ec.stockapp.plataforma.negocio.ServicioReemplazoDueno reemplazoDueno,
            ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso recuperacion) {
        this.recuperacion = recuperacion;
        this.reemplazoDueno = reemplazoDueno;
        this.correcciones = correcciones;
        this.negocios = negocios;
        this.alta = alta;
    }

    private static long admin() {
        return ContextoActual.requerido().cuentaId();
    }

    @GetMapping("/resumen")
    public Map<String, Long> resumen() {
        return negocios.resumen();
    }

    @GetMapping("/negocios")
    public ServicioNegocios.Pagina buscar(@RequestParam(required = false) String texto, @RequestParam(required = false) String estado,
            @RequestParam(required = false) String orden, @RequestParam(defaultValue = "25") int limite,
            @RequestParam(defaultValue = "0") int desplazamiento) {
        return negocios.buscar(texto, estado, orden, limite, desplazamiento);
    }

    @GetMapping("/negocios/{id}")
    public ServicioNegocios.Negocio ficha(@PathVariable long id) {
        return negocios.ficha(id);
    }

    /** La contraseña temporal del dueño se muestra una sola vez, en esta respuesta. */
    @PostMapping("/negocios")
    public ServicioAlta.Resultado crear(@Valid @RequestBody AltaPeticion p) {
        return alta.crear(admin(), new ServicioAlta.Peticion(p.ruc().trim(), p.razonSocial(), p.nombreComercial(), p.tipoContribuyente(),
                p.regimen(), p.tipoNegocioId(), p.nombrePrimerLocal(), p.duenoCorreo(), p.duenoNombre(), p.duenoTelefono()));
    }

    @GetMapping("/negocios/{id}/alta")
    public ServicioAlta.Resultado avance(@PathVariable long id) {
        return alta.avance(id);
    }

    @PostMapping("/negocios/{id}/alta/reintentar")
    public ServicioAlta.Resultado reintentar(@PathVariable long id) {
        return alta.reintentar(admin(), id);
    }

    @PostMapping("/negocios/{id}/suspender")
    public ServicioNegocios.Negocio suspender(@PathVariable long id, @Valid @RequestBody MotivoPeticion p) {
        return negocios.cambiarEstado(admin(), id, ServicioNegocios.Accion.SUSPENDER, p.motivo(), null);
    }

    @PostMapping("/negocios/{id}/reactivar")
    public ServicioNegocios.Negocio reactivar(@PathVariable long id, @Valid @RequestBody MotivoPeticion p) {
        return negocios.cambiarEstado(admin(), id, ServicioNegocios.Accion.REACTIVAR, p.motivo(), null);
    }

    @PostMapping("/negocios/{id}/baja")
    @RequiereReautenticacion
    public ServicioNegocios.Negocio baja(@PathVariable long id, @Valid @RequestBody BajaPeticion p) {
        return negocios.cambiarEstado(admin(), id, ServicioNegocios.Accion.DAR_DE_BAJA, p.motivo(), p.confirmacionRuc());
    }

    /** RF-58: corrige RUC, razón social o tipo de contribuyente tras verificar documentos; queda el valor anterior y qué se verificó. */
    @PostMapping("/negocios/{id}/correccion")
    @RequiereReautenticacion
    public ServicioNegocios.Negocio corregir(@PathVariable long id, @Valid @RequestBody CorreccionPeticion p) {
        return correcciones.corregir(admin(), id, new ec.stockapp.plataforma.negocio.ServicioCorrecciones.Correccion(p.ruc(), p.razonSocial(), p.tipoContribuyente(), p.verificado(), p.motivo()));
    }

    @GetMapping("/negocios/{id}/duenos")
    public java.util.List<ec.stockapp.plataforma.integracion.ClienteIdentidad.DuenoActual> duenos(@PathVariable long id) {
        return reemplazoDueno.duenos(id);
    }

    /** RF-57: la contraseña temporal sale una sola vez, en esta respuesta. */
    @PostMapping("/negocios/{id}/reemplazo-dueno")
    @RequiereReautenticacion
    public ec.stockapp.plataforma.negocio.ServicioReemplazoDueno.Resultado reemplazarDueno(@PathVariable long id, @Valid @RequestBody ReemplazoPeticion p) {
        return reemplazoDueno.reemplazar(admin(), id, new ec.stockapp.plataforma.negocio.ServicioReemplazoDueno.Peticion(p.membresiaId(), p.nombre(), p.correo(), p.telefono(),
                p.verificado(), p.documentoTraspaso(), p.motivo()));
    }

    @GetMapping("/negocios/{id}/miembros")
    public java.util.List<ec.stockapp.plataforma.integracion.ClienteIdentidad.MiembroActual> miembros(@PathVariable long id) {
        return recuperacion.miembros(id);
    }

    /** RF-47/60: contraseña temporal (y correo nuevo opcional) tras verificar; sale una sola vez en esta respuesta. */
    @PostMapping("/negocios/{id}/recuperar-acceso")
    @RequiereReautenticacion
    public ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso.Resultado recuperarAcceso(@PathVariable long id, @Valid @RequestBody RecuperacionPeticion p) {
        return recuperacion.recuperar(admin(), id, new ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso.Peticion(p.membresiaId(), p.correoNuevo(), p.verificado(), p.motivo()));
    }
}
