package ec.stockapp.inventarioventas.web;

import static ec.stockapp.inventarioventas.comun.Contexto.negocio;

import ec.stockapp.inventarioventas.comun.Pagina;
import ec.stockapp.inventarioventas.venta.ServicioClientes;
import ec.stockapp.inventarioventas.venta.ServicioDevoluciones;
import ec.stockapp.inventarioventas.venta.ServicioVentas;
import ec.stockapp.inventarioventas.venta.VistasVentas.*;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Ventas, devoluciones, anulaciones, clientes y panel. El permiso de cada acción lo comprueba el servicio. */
@RestController
@RequestMapping("/api/v1")
public class ControladorVentas {

    private final ServicioVentas ventas;
    private final ServicioDevoluciones devoluciones;
    private final ServicioClientes clientes;

    public ControladorVentas(ServicioVentas ventas, ServicioDevoluciones devoluciones, ServicioClientes clientes) {
        this.ventas = ventas;
        this.devoluciones = devoluciones;
        this.clientes = clientes;
    }

    @PostMapping("/ventas")
    @ResponseStatus(HttpStatus.CREATED)
    public Venta registrar(@RequestBody NuevaVenta v) {
        return ventas.registrar(negocio(), v);
    }

    @GetMapping("/ventas")
    public PaginaVentas listar(@RequestParam(required = false) Long localId, @RequestParam(required = false) LocalDate desde, @RequestParam(required = false) LocalDate hasta,
            @RequestParam(required = false) Long vendedorId, @RequestParam(required = false) Long productoId, @RequestParam(required = false) Long clienteId,
            @RequestParam(required = false) Long numero, @RequestParam(required = false) Boolean anuladas, @RequestParam(required = false) Long cursor,
            @RequestParam(defaultValue = "50") int limite) {
        return ventas.listar(negocio(), localId, desde, hasta, vendedorId, productoId, clienteId, numero, anuladas, cursor, limite);
    }

    @GetMapping("/ventas/{id}")
    public Venta ver(@PathVariable long id) {
        return ventas.ver(negocio(), id);
    }

    @PostMapping("/ventas/{id}/anular")
    @ResponseStatus(HttpStatus.CREATED)
    public Venta anular(@PathVariable long id, @RequestBody AnularVenta a) {
        return ventas.anular(negocio(), id, a);
    }

    @PostMapping("/devoluciones/clientes")
    @ResponseStatus(HttpStatus.CREATED)
    public Devolucion deCliente(@RequestBody DevolucionCliente d) {
        return devoluciones.deCliente(negocio(), d);
    }

    @PostMapping("/devoluciones/proveedores")
    @ResponseStatus(HttpStatus.CREATED)
    public Devolucion aProveedor(@RequestBody DevolucionProveedor d) {
        return devoluciones.aProveedor(negocio(), d);
    }

    @GetMapping("/panel")
    public Panel panel(@RequestParam(required = false) Long localId, @RequestParam(required = false) LocalDate desde, @RequestParam(required = false) LocalDate hasta) {
        return ventas.panel(negocio(), localId, desde, hasta);
    }

    // ---------- Clientes ----------

    @PostMapping("/clientes")
    @ResponseStatus(HttpStatus.CREATED)
    public Cliente crearCliente(@RequestBody DatosCliente d) {
        return clientes.crear(negocio(), d);
    }

    @GetMapping("/clientes")
    public Pagina<Cliente> clientes(@RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean soloActivos, @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "50") int tamano) {
        return clientes.listar(negocio(), q, soloActivos, pagina, tamano);
    }

    @GetMapping("/clientes/{id}")
    public Cliente cliente(@PathVariable long id) {
        return clientes.ver(negocio(), id);
    }

    @PutMapping("/clientes/{id}")
    public Cliente editarCliente(@PathVariable long id, @RequestBody DatosCliente d) {
        return clientes.editar(negocio(), id, d);
    }

    @PostMapping("/clientes/{id}/desactivar")
    public Cliente desactivarCliente(@PathVariable long id) {
        return clientes.cambiarEstado(negocio(), id, false);
    }

    @PostMapping("/clientes/{id}/activar")
    public Cliente activarCliente(@PathVariable long id) {
        return clientes.cambiarEstado(negocio(), id, true);
    }
}
