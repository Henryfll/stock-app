package ec.stockapp.plataforma.integracion;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class ClienteIdentidadHttp implements ClienteIdentidad {

    private final RestClient cliente;
    private final EmisorTokenServicio emisor;

    public ClienteIdentidadHttp(String url, EmisorTokenServicio emisor) {
        var fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        fabrica.setReadTimeout(Duration.ofSeconds(5));
        this.cliente = RestClient.builder().baseUrl(url).requestFactory(fabrica).build();
        this.emisor = emisor;
    }

    private String token() {
        return emisor.emitir("identidad", List.of("alta", "referencias"));
    }

    @Override
    public Dueno altaDeNegocio(long negocioId, String estado, String correo, String nombre, String telefono) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("negocioId", negocioId);
        cuerpo.put("estado", estado);
        cuerpo.put("correo", correo);
        cuerpo.put("nombre", nombre);
        cuerpo.put("telefono", telefono);
        return llamar(() -> cliente.post().uri("/internal/altas").header("X-Token-Servicio", token())
                .contentType(MediaType.APPLICATION_JSON).body(cuerpo).retrieve().body(Dueno.class));
    }

    @Override
    public void confirmarEstado(SobreEvento evento) {
        llamar(() -> cliente.post().uri("/internal/referencias/negocio").header("X-Token-Servicio", token())
                .contentType(MediaType.APPLICATION_JSON).body(evento).retrieve().toBodilessEntity());
    }

    @Override
    public List<DuenoActual> duenos(long negocioId) {
        return llamar(() -> java.util.Arrays.asList(cliente.post().uri("/internal/duenos/listar").header("X-Token-Servicio", emisor.emitir("identidad", List.of("duenos")))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("negocioId", negocioId)).retrieve().body(DuenoActual[].class)));
    }

    @Override
    public DuenoReemplazado reemplazarDueno(long adminCuentaId, long negocioId, long membresiaId, String nombre, String correo, String telefono) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("adminCuentaId", adminCuentaId);
        cuerpo.put("negocioId", negocioId);
        cuerpo.put("membresiaId", membresiaId);
        cuerpo.put("nombre", nombre);
        cuerpo.put("correo", correo);
        cuerpo.put("telefono", telefono);
        return llamar(() -> cliente.post().uri("/internal/duenos/reemplazo").header("X-Token-Servicio", emisor.emitir("identidad", List.of("duenos")))
                .contentType(MediaType.APPLICATION_JSON).body(cuerpo).retrieve().body(DuenoReemplazado.class));
    }

    @Override
    public List<MiembroActual> miembros(long negocioId) {
        return llamar(() -> java.util.Arrays.asList(cliente.post().uri("/internal/miembros/listar").header("X-Token-Servicio", emisor.emitir("identidad", List.of("duenos")))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("negocioId", negocioId)).retrieve().body(MiembroActual[].class)));
    }

    @Override
    public AccesoRecuperado recuperarAcceso(long adminCuentaId, long negocioId, long membresiaId, String correoNuevo) {
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("adminCuentaId", adminCuentaId);
        cuerpo.put("negocioId", negocioId);
        cuerpo.put("membresiaId", membresiaId);
        cuerpo.put("correoNuevo", correoNuevo);
        return llamar(() -> cliente.post().uri("/internal/miembros/recuperacion").header("X-Token-Servicio", emisor.emitir("identidad", List.of("duenos")))
                .contentType(MediaType.APPLICATION_JSON).body(cuerpo).retrieve().body(AccesoRecuperado.class));
    }

    /** Traduce el {@code code} del problem+json de identidad; cualquier otra falla es "servicio no disponible". */
    private static <T> T llamar(java.util.function.Supplier<T> llamada) {
        try {
            return llamada.get();
        } catch (org.springframework.web.client.RestClientResponseException e) {
            if (e.getStatusCode().is4xxClientError()) {
                try {
                    Map<?, ?> cuerpo = e.getResponseBodyAs(Map.class);
                    return rechazar(CodigoError.valueOf(String.valueOf(cuerpo.get("code"))));
                } catch (RuntimeException ignorada) {
                    // cuerpo ilegible o código desconocido
                }
            }
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        } catch (RestClientException e) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
    }

    private static <T> T rechazar(CodigoError codigo) {
        throw new ErrorNegocio(codigo);
    }
}
