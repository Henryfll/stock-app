package ec.stockapp.inventarioventas.web;

import static ec.stockapp.inventarioventas.comun.Contexto.negocio;

import ec.stockapp.inventarioventas.foto.ServicioFotos;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Foto del producto: se sube, se ve y se quita. Solo JPEG, PNG o WebP de hasta 2 MB, verificados por sus bytes. */
@RestController
@RequestMapping("/api/v1/productos/{id}/foto")
public class ControladorFotos {

    private final ServicioFotos fotos;

    public ControladorFotos(ServicioFotos fotos) {
        this.fotos = fotos;
    }

    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> subir(@PathVariable long id, @RequestParam("archivo") MultipartFile archivo) throws IOException {
        if (archivo.isEmpty()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Elige una foto.");
        }
        return Map.of("fotoClave", fotos.subir(negocio(), id, archivo.getBytes()));
    }

    @GetMapping
    public ResponseEntity<byte[]> ver(@PathVariable long id) {
        ServicioFotos.Foto f = fotos.ver(negocio(), id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.tipo())).header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300").body(f.bytes());
    }

    @DeleteMapping
    public ResponseEntity<Void> quitar(@PathVariable long id) {
        fotos.quitar(negocio(), id);
        return ResponseEntity.noContent().build();
    }
}
