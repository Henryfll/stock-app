package ec.stockapp.inventarioventas.web;

import static ec.stockapp.inventarioventas.comun.Contexto.negocio;

import ec.stockapp.inventarioventas.comun.Pagina;
import ec.stockapp.inventarioventas.inventario.ServicioConsultas;
import ec.stockapp.inventarioventas.inventario.ServicioConteos;
import ec.stockapp.inventarioventas.inventario.ServicioMovimientos;
import ec.stockapp.inventarioventas.inventario.Vistas.AprobarConteo;
import ec.stockapp.inventarioventas.inventario.Vistas.Baja;
import ec.stockapp.inventarioventas.inventario.Vistas.CompletarCosto;
import ec.stockapp.inventarioventas.inventario.Vistas.Conteo;
import ec.stockapp.inventarioventas.inventario.Vistas.ConteoNuevo;
import ec.stockapp.inventarioventas.inventario.Vistas.Documento;
import ec.stockapp.inventarioventas.inventario.Vistas.Entrada;
import ec.stockapp.inventarioventas.inventario.Vistas.LineaConteo;
import ec.stockapp.inventarioventas.inventario.Vistas.MinimoPeticion;
import ec.stockapp.inventarioventas.inventario.Vistas.PaginaKardex;
import ec.stockapp.inventarioventas.inventario.Vistas.StockLocal;
import ec.stockapp.inventarioventas.inventario.Vistas.StockProducto;
import ec.stockapp.inventarioventas.inventario.Vistas.Transferencia;
import ec.stockapp.inventarioventas.inventario.Vistas.Vencimiento;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernelweb.RequierePermiso;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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

/** Movimientos de stock, kárdex, conteos, stock mínimo y caducidad. El permiso fino de cada acción lo comprueba el servicio. */
@RestController
@RequestMapping("/api/v1")
public class ControladorInventario {

    private final ServicioMovimientos movimientos;
    private final ServicioConsultas consultas;
    private final ServicioConteos conteos;

    public ControladorInventario(ServicioMovimientos movimientos, ServicioConsultas consultas, ServicioConteos conteos) {
        this.movimientos = movimientos;
        this.consultas = consultas;
        this.conteos = conteos;
    }

    // ---------- Documentos que cambian stock (idempotentes por operacionId) ----------

    @PostMapping("/entradas")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.REGISTRAR_ENTRADAS)
    public Documento entrada(@RequestBody Entrada e) {
        return movimientos.entrada(negocio(), e);
    }

    @PostMapping("/bajas")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.DAR_DE_BAJA)
    public Documento baja(@RequestBody Baja b) {
        return movimientos.baja(negocio(), b);
    }

    @PostMapping("/transferencias")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.TRANSFERIR)
    public Documento transferencia(@RequestBody Transferencia t) {
        return movimientos.transferencia(negocio(), t);
    }

    @PostMapping("/costos/completar")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.VER_COSTOS_Y_UTILIDAD)
    public Documento completarCosto(@RequestBody CompletarCosto c) {
        return movimientos.completarCosto(negocio(), c);
    }

    // ---------- Consultas ----------

    @GetMapping("/kardex")
    @RequierePermiso(Permiso.VER_STOCK)
    public PaginaKardex kardex(@RequestParam(required = false) Long productoId, @RequestParam(required = false) Long localId, @RequestParam(required = false) Long loteId,
            @RequestParam(defaultValue = "false") boolean sinCosto, @RequestParam(required = false) LocalDate desde, @RequestParam(required = false) LocalDate hasta,
            @RequestParam(required = false) Long cursor, @RequestParam(defaultValue = "50") int limite) {
        return consultas.kardex(negocio(), productoId, localId, loteId, sinCosto, desde, hasta, cursor, limite);
    }

    @GetMapping("/stock/productos/{id}")
    @RequierePermiso(Permiso.VER_STOCK)
    public StockProducto stockDeProducto(@PathVariable long id) {
        return consultas.stockDeProducto(negocio(), id);
    }

    @GetMapping("/stock")
    @RequierePermiso(Permiso.VER_STOCK)
    public Pagina<StockLocal> stockDelLocal(@RequestParam long localId, @RequestParam(defaultValue = "false") boolean soloReponer, @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int pagina, @RequestParam(defaultValue = "50") int tamano) {
        return consultas.stockDelLocal(negocio(), localId, soloReponer, q, pagina, tamano);
    }

    @PutMapping("/stock-minimo")
    @RequierePermiso(Permiso.DEFINIR_STOCK_MINIMO_Y_LOTES)
    public void minimo(@RequestBody MinimoPeticion m) {
        consultas.definirMinimo(negocio(), m.productoId(), m.localId(), m.minimo());
    }

    @GetMapping("/lotes/vencimientos")
    @RequierePermiso(Permiso.VER_STOCK)
    public List<Vencimiento> vencimientos(@RequestParam(required = false) Long localId, @RequestParam(required = false) Integer dias) {
        return consultas.vencimientos(negocio(), localId, dias);
    }

    @GetMapping("/configuracion/aviso-caducidad")
    @RequierePermiso(Permiso.VER_STOCK)
    public Map<String, Integer> avisoCaducidad() {
        return Map.of("dias", consultas.diasDeAviso(negocio()));
    }

    @PutMapping("/configuracion/aviso-caducidad")
    @RequierePermiso(Permiso.DEFINIR_STOCK_MINIMO_Y_LOTES)
    public Map<String, Integer> definirAvisoCaducidad(@RequestBody Map<String, Integer> cuerpo) {
        return Map.of("dias", consultas.definirDiasDeAviso(negocio(), cuerpo.get("dias")));
    }

    // ---------- Conteos ----------

    @PostMapping("/conteos")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.HACER_CONTEOS)
    public Conteo iniciarConteo(@RequestBody ConteoNuevo c) {
        return conteos.iniciar(negocio(), c);
    }

    @GetMapping("/conteos")
    @RequierePermiso(Permiso.HACER_CONTEOS)
    public java.util.List<Conteo> listarConteos(@RequestParam(required = false) String estado) {
        return conteos.listar(negocio(), estado);
    }

    @GetMapping("/conteos/{id}")
    @RequierePermiso(Permiso.HACER_CONTEOS)
    public Conteo verConteo(@PathVariable long id) {
        return conteos.ver(negocio(), id);
    }

    @PutMapping("/conteos/{id}/lineas")
    @RequierePermiso(Permiso.HACER_CONTEOS)
    public Conteo contar(@PathVariable long id, @RequestBody LineaConteo l) {
        return conteos.contar(negocio(), id, l);
    }

    @PostMapping("/conteos/{id}/enviar")
    @RequierePermiso(Permiso.HACER_CONTEOS)
    public Conteo enviarConteo(@PathVariable long id) {
        return conteos.enviar(negocio(), id);
    }

    @PostMapping("/conteos/{id}/cancelar")
    @RequierePermiso(Permiso.HACER_CONTEOS)
    public Conteo cancelarConteo(@PathVariable long id) {
        return conteos.cancelar(negocio(), id);
    }

    @PostMapping("/conteos/{id}/aprobar")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(Permiso.APROBAR_AJUSTES_DE_CONTEO)
    public Documento aprobarConteo(@PathVariable long id, @RequestBody AprobarConteo a) {
        return conteos.aprobar(negocio(), id, a.operacionId());
    }
}
