package ec.stockapp.inventarioventas.web;

import static ec.stockapp.inventarioventas.comun.Contexto.negocio;

import ec.stockapp.inventarioventas.carga.ServicioCargaExcel;
import ec.stockapp.inventarioventas.carga.ServicioCargaExcel.Carga;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.io.IOException;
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
import org.springframework.web.multipart.MultipartFile;

/** Carga inicial con Excel: plantilla, validación sin guardar y confirmación. */
@RestController
@RequestMapping("/api/v1/cargas")
public class ControladorCarga {

    private final ServicioCargaExcel servicio;

    public ControladorCarga(ServicioCargaExcel servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/plantilla")
    public ResponseEntity<byte[]> plantilla() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"plantilla-carga-inicial.xlsx\"").header("X-Content-Type-Options", "nosniff").body(servicio.plantilla(negocio()));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Carga validar(@RequestParam("archivo") MultipartFile archivo) throws IOException {
        if (archivo.isEmpty()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Elige un archivo.");
        }
        return servicio.validar(negocio(), archivo.getOriginalFilename(), archivo.getBytes());
    }

    @PostMapping("/{id}/confirmar")
    public Carga confirmar(@PathVariable long id) {
        return servicio.confirmar(negocio(), id);
    }

    @GetMapping("/{id}")
    public Carga ver(@PathVariable long id) {
        return servicio.ver(negocio(), id);
    }

    @GetMapping
    public List<Carga> listar() {
        return servicio.listar(negocio());
    }
}
