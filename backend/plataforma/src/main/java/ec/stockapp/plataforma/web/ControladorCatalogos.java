package ec.stockapp.plataforma.web;

import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernelweb.RequiereReautenticacion;
import ec.stockapp.kernelweb.SoloAdministrador;
import ec.stockapp.plataforma.catalogo.ServicioCatalogos;
import ec.stockapp.plataforma.registro.RegistroAdmin;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Catálogos globales (AD-50 a AD-54) y registro del administrador (AD-60 a AD-62). */
@RestController
@RequestMapping("/admin/api/v1")
@SoloAdministrador
public class ControladorCatalogos {

    public record TarifaNueva(@NotBlank String nombre, @NotBlank String clase, BigDecimal porcentaje, LocalDate rigeDesde) {
    }

    public record TarifaCambio(String nombre, BigDecimal porcentaje, LocalDate rigeDesde) {
    }

    public record Reemplazo(Long reemplazadaPor) {
    }

    public record FormaNueva(@NotBlank String nombre) {
    }

    public record FormaCambio(String nombre, Boolean activa) {
    }

    public record TipoNuevo(@NotBlank String nombre, boolean controlaLotes, List<String> categorias) {
    }

    public record TipoCambio(String nombre, Boolean controlaLotes, Boolean activo, List<String> categorias) {
    }

    private final ServicioCatalogos catalogos;
    private final RegistroAdmin registro;

    public ControladorCatalogos(ServicioCatalogos catalogos, RegistroAdmin registro) {
        this.catalogos = catalogos;
        this.registro = registro;
    }

    private static long admin() {
        return ContextoActual.requerido().cuentaId();
    }

    @GetMapping("/tarifas-iva")
    public List<ServicioCatalogos.Tarifa> tarifas() {
        return catalogos.tarifas();
    }

    @PostMapping("/tarifas-iva")
    @RequiereReautenticacion
    public ServicioCatalogos.Tarifa crearTarifa(@Valid @RequestBody TarifaNueva p) {
        return catalogos.crearTarifa(admin(), p.nombre(), p.clase(), p.porcentaje(), p.rigeDesde());
    }

    @PutMapping("/tarifas-iva/{id}")
    @RequiereReautenticacion
    public ServicioCatalogos.Tarifa cambiarTarifa(@PathVariable long id, @RequestBody TarifaCambio p) {
        return catalogos.actualizarTarifa(admin(), id, p.nombre(), p.porcentaje(), p.rigeDesde());
    }

    @GetMapping("/tarifas-iva/{id}/impacto")
    public ServicioCatalogos.Impacto impacto(@PathVariable long id) {
        return catalogos.impactoDeDesactivar(id);
    }

    @PostMapping("/tarifas-iva/{id}/desactivar")
    @RequiereReautenticacion
    public ServicioCatalogos.Tarifa desactivarTarifa(@PathVariable long id, @RequestBody Reemplazo p) {
        return catalogos.desactivarTarifa(admin(), id, p.reemplazadaPor());
    }

    @GetMapping("/formas-pago")
    public List<ServicioCatalogos.FormaPago> formas() {
        return catalogos.formasDePago();
    }

    @PostMapping("/formas-pago")
    public ServicioCatalogos.FormaPago crearForma(@Valid @RequestBody FormaNueva p) {
        return catalogos.crearFormaDePago(admin(), p.nombre());
    }

    @PutMapping("/formas-pago/{id}")
    public ServicioCatalogos.FormaPago cambiarForma(@PathVariable long id, @RequestBody FormaCambio p) {
        return catalogos.actualizarFormaDePago(admin(), id, p.nombre(), p.activa());
    }

    @GetMapping("/tipos-negocio")
    public List<ServicioCatalogos.TipoNegocio> tipos() {
        return catalogos.tiposDeNegocio();
    }

    @PostMapping("/tipos-negocio")
    public ServicioCatalogos.TipoNegocio crearTipo(@Valid @RequestBody TipoNuevo p) {
        return catalogos.crearTipoDeNegocio(admin(), p.nombre(), p.controlaLotes(), p.categorias());
    }

    @PutMapping("/tipos-negocio/{id}")
    public ServicioCatalogos.TipoNegocio cambiarTipo(@PathVariable long id, @RequestBody TipoCambio p) {
        return catalogos.actualizarTipoDeNegocio(admin(), id, p.nombre(), p.controlaLotes(), p.activo(), p.categorias());
    }

    @GetMapping("/contacto-soporte")
    public ServicioCatalogos.Contacto contacto() {
        return catalogos.contacto();
    }

    @PutMapping("/contacto-soporte")
    public ServicioCatalogos.Contacto cambiarContacto(@RequestBody ServicioCatalogos.Contacto p) {
        return catalogos.actualizarContacto(admin(), p.telefono(), p.whatsapp());
    }

    @GetMapping("/registro")
    public List<RegistroAdmin.Entrada> registro(@RequestParam(required = false) Long admin, @RequestParam(required = false) String accion,
            @RequestParam(required = false) Long negocioId, @RequestParam(required = false) Instant desde,
            @RequestParam(required = false) Instant hasta, @RequestParam(defaultValue = "50") int limite,
            @RequestParam(defaultValue = "0") int desplazamiento) {
        return registro.consultar(admin, accion, negocioId, desde, hasta, limite, desplazamiento);
    }
}
