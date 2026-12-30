package ec.stockapp.plataforma.web;

import ec.stockapp.plataforma.exportacion.ServicioExportaciones;
import ec.stockapp.plataforma.exportacion.ServicioExportaciones.Exportacion;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Descarga de los datos del negocio (RF-45): solo el dueño; el archivo sale por un enlace firmado de vida corta. */
@RestController
@RequestMapping("/api/v1/exportaciones")
public class ControladorExportaciones {

    private final ServicioExportaciones servicio;

    public ControladorExportaciones(ServicioExportaciones servicio) {
        this.servicio = servicio;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Exportacion solicitar() {
        return servicio.solicitar();
    }

    @GetMapping
    public List<Exportacion> listar() {
        return servicio.listar();
    }

    @GetMapping("/{id}")
    public Exportacion ver(@PathVariable long id) {
        return servicio.ver(id);
    }

    /** El enlace es firmado y vence pronto; además pasa por la sesión del gateway como cualquier otra ruta. */
    @GetMapping("/{id}/archivo")
    public ResponseEntity<byte[]> archivo(@PathVariable long id, @RequestParam long negocio, @RequestParam long vence, @RequestParam String firma) {
        byte[] zip = servicio.descargar(negocio, id, vence, firma);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip")).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"mis-datos.zip\"")
                .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "no-store").body(zip);
    }
}
