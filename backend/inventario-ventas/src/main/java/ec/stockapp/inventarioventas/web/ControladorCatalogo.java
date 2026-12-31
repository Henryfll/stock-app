package ec.stockapp.inventarioventas.web;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.negocio;
import static ec.stockapp.inventarioventas.comun.Contexto.tiene;

import ec.stockapp.inventarioventas.catalogo.ServicioClasificaciones;
import ec.stockapp.inventarioventas.catalogo.ServicioClasificaciones.Categoria;
import ec.stockapp.inventarioventas.catalogo.ServicioClasificaciones.Unidad;
import ec.stockapp.inventarioventas.local.ServicioLocales;
import ec.stockapp.inventarioventas.local.ServicioLocales.Local;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernelweb.RequierePermiso;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Locales, categorías y unidades del negocio. Leer no pide permiso especial: lo necesita cualquiera que venda. */
@RestController
@RequestMapping("/api/v1")
public class ControladorCatalogo {

    public record LocalDatos(@NotBlank String nombre, String direccion, String telefono, String codigoSri) {
    }

    public record NombreDatos(@NotBlank String nombre) {
    }

    public record UnidadDatos(@NotBlank String nombre, @NotBlank String abreviatura) {
    }

    private final ServicioLocales locales;
    private final ServicioClasificaciones clasificaciones;
    private final ec.stockapp.inventarioventas.referencias.ServicioReferencias referencias;

    public ControladorCatalogo(ServicioLocales locales, ServicioClasificaciones clasificaciones, ec.stockapp.inventarioventas.referencias.ServicioReferencias referencias) {
        this.referencias = referencias;
        this.locales = locales;
        this.clasificaciones = clasificaciones;
    }

    /** Formas de pago activas para elegir al vender; el catálogo lo administra la plataforma. */
    @GetMapping("/formas-pago")
    public List<ec.stockapp.inventarioventas.referencias.ServicioReferencias.FormaPago> formasDePago() {
        return referencias.formasDePagoActivas();
    }

    // ---------- Locales ----------

    @GetMapping("/locales")
    public List<Local> locales(@RequestParam(defaultValue = "false") boolean soloActivos) {
        boolean todos = ec.stockapp.kernel.seguridad.ContextoActual.requerido().esDueno() || tiene(Permiso.ADMINISTRAR_LOCALES);
        return locales.listar(negocio(), todos, soloActivos);
    }

    @PostMapping("/locales")
    @RequierePermiso(Permiso.ADMINISTRAR_LOCALES)
    public Local crearLocal(@Valid @RequestBody LocalDatos d) {
        return locales.crear(negocio(), actor(), d.nombre(), d.direccion(), d.telefono(), d.codigoSri());
    }

    @PutMapping("/locales/{id}")
    @RequierePermiso(Permiso.ADMINISTRAR_LOCALES)
    public Local editarLocal(@PathVariable long id, @Valid @RequestBody LocalDatos d) {
        return locales.editar(negocio(), actor(), id, d.nombre(), d.direccion(), d.telefono(), d.codigoSri());
    }

    @PostMapping("/locales/{id}/desactivar")
    @RequierePermiso(Permiso.ADMINISTRAR_LOCALES)
    public Local desactivarLocal(@PathVariable long id) {
        return locales.desactivar(negocio(), actor(), id);
    }

    @PostMapping("/locales/{id}/reactivar")
    @RequierePermiso(Permiso.ADMINISTRAR_LOCALES)
    public Local reactivarLocal(@PathVariable long id) {
        return locales.reactivar(negocio(), actor(), id);
    }

    // ---------- Categorías ----------

    @GetMapping("/categorias")
    public List<Categoria> categorias(@RequestParam(defaultValue = "false") boolean soloActivas) {
        return clasificaciones.categorias(negocio(), soloActivas);
    }

    @PostMapping("/categorias")
    @RequierePermiso(Permiso.ADMINISTRAR_CATEGORIAS)
    public Categoria crearCategoria(@Valid @RequestBody NombreDatos d) {
        return clasificaciones.crearCategoria(negocio(), actor(), d.nombre());
    }

    @PutMapping("/categorias/{id}")
    @RequierePermiso(Permiso.ADMINISTRAR_CATEGORIAS)
    public Categoria renombrarCategoria(@PathVariable long id, @Valid @RequestBody NombreDatos d) {
        return clasificaciones.renombrarCategoria(negocio(), actor(), id, d.nombre());
    }

    @PostMapping("/categorias/{id}/desactivar")
    @RequierePermiso(Permiso.ADMINISTRAR_CATEGORIAS)
    public Categoria desactivarCategoria(@PathVariable long id) {
        return clasificaciones.activarCategoria(negocio(), actor(), id, false);
    }

    @PostMapping("/categorias/{id}/activar")
    @RequierePermiso(Permiso.ADMINISTRAR_CATEGORIAS)
    public Categoria activarCategoria(@PathVariable long id) {
        return clasificaciones.activarCategoria(negocio(), actor(), id, true);
    }

    // ---------- Unidades ----------

    @GetMapping("/unidades")
    public List<Unidad> unidades(@RequestParam(defaultValue = "false") boolean soloActivas) {
        return clasificaciones.unidades(negocio(), soloActivas);
    }

    @PostMapping("/unidades")
    @RequierePermiso(Permiso.ADMINISTRAR_CATEGORIAS)
    public Unidad crearUnidad(@Valid @RequestBody UnidadDatos d) {
        return clasificaciones.crearUnidad(negocio(), actor(), d.nombre(), d.abreviatura());
    }

    @PostMapping("/unidades/{id}/desactivar")
    @RequierePermiso(Permiso.ADMINISTRAR_CATEGORIAS)
    public Unidad desactivarUnidad(@PathVariable long id) {
        return clasificaciones.activarUnidad(negocio(), actor(), id, false);
    }

    @PostMapping("/unidades/{id}/activar")
    @RequierePermiso(Permiso.ADMINISTRAR_CATEGORIAS)
    public Unidad activarUnidad(@PathVariable long id) {
        return clasificaciones.activarUnidad(negocio(), actor(), id, true);
    }
}
