package ec.stockapp.inventarioventas.web;

import static ec.stockapp.inventarioventas.comun.Contexto.actor;
import static ec.stockapp.inventarioventas.comun.Contexto.negocio;

import ec.stockapp.inventarioventas.comun.Pagina;
import ec.stockapp.inventarioventas.producto.Modelo.Datos;
import ec.stockapp.inventarioventas.producto.Modelo.DatosPresentacion;
import ec.stockapp.inventarioventas.producto.Modelo.ItemResuelto;
import ec.stockapp.inventarioventas.producto.Modelo.Producto;
import ec.stockapp.inventarioventas.producto.Modelo.Tarifa;
import ec.stockapp.inventarioventas.producto.ServicioProductos;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernelweb.RequierePermiso;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/v1")
public class ControladorProductos {

    public record Duplicado(@NotBlank String nombre) {
    }

    public record CodigoNuevo(@NotBlank String codigo, Long presentacionId, Boolean principal) {
    }

    private final ServicioProductos productos;

    public ControladorProductos(ServicioProductos productos) {
        this.productos = productos;
    }

    @GetMapping("/tarifas-iva")
    public List<Tarifa> tarifas() {
        return productos.tarifasVigentes();
    }

    @GetMapping("/productos")
    public Pagina<Producto> buscar(@RequestParam(required = false) String q, @RequestParam(required = false) Long categoriaId,
            @RequestParam(defaultValue = "0") int pagina, @RequestParam(defaultValue = "50") int tamano) {
        return productos.buscar(negocio(), q, categoriaId, pagina, tamano);
    }

    @GetMapping("/productos/{id}")
    public Producto obtener(@PathVariable long id) {
        return productos.obtener(negocio(), id);
    }

    @GetMapping("/codigos/{codigo}")
    public ItemResuelto resolver(@PathVariable String codigo) {
        return productos.resolverCodigo(negocio(), codigo);
    }

    @PostMapping("/productos")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto crear(@RequestBody Datos d) {
        return productos.crear(negocio(), actor(), d);
    }

    @PutMapping("/productos/{id}")
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto editar(@PathVariable long id, @RequestBody Datos d) {
        return productos.editar(negocio(), actor(), id, d);
    }

    @DeleteMapping("/productos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public void eliminar(@PathVariable long id) {
        productos.eliminar(negocio(), actor(), id);
    }

    @PostMapping("/productos/{id}/duplicar")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto duplicar(@PathVariable long id, @org.springframework.validation.annotation.Validated @RequestBody Duplicado d) {
        return productos.duplicar(negocio(), actor(), id, d.nombre());
    }

    @PostMapping("/productos/{id}/presentaciones")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto agregarPresentacion(@PathVariable long id, @RequestBody DatosPresentacion d) {
        return productos.agregarPresentacion(negocio(), actor(), id, d);
    }

    @PutMapping("/presentaciones/{id}")
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto editarPresentacion(@PathVariable long id, @RequestBody DatosPresentacion d) {
        return productos.editarPresentacion(negocio(), actor(), id, d);
    }

    @PostMapping("/presentaciones/{id}/desactivar")
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto desactivarPresentacion(@PathVariable long id) {
        return productos.activarPresentacion(negocio(), actor(), id, false);
    }

    @PostMapping("/presentaciones/{id}/activar")
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto activarPresentacion(@PathVariable long id) {
        return productos.activarPresentacion(negocio(), actor(), id, true);
    }

    @PostMapping("/productos/{id}/codigos")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto agregarCodigo(@PathVariable long id, @RequestBody CodigoNuevo c) {
        return productos.agregarCodigo(negocio(), actor(), id, c.presentacionId(), c.codigo(), Boolean.TRUE.equals(c.principal()));
    }

    @PostMapping("/codigos/{id}/principal")
    @RequierePermiso(Permiso.GESTIONAR_PRODUCTOS)
    public Producto hacerPrincipal(@PathVariable long id) {
        return productos.hacerPrincipal(negocio(), actor(), id);
    }
}
