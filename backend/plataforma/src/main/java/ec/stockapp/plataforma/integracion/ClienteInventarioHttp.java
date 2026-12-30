package ec.stockapp.plataforma.integracion;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class ClienteInventarioHttp implements ClienteInventario {

    private final RestClient cliente;
    private final EmisorTokenServicio emisor;

    public ClienteInventarioHttp(String url, EmisorTokenServicio emisor) {
        var fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        fabrica.setReadTimeout(Duration.ofSeconds(5));
        this.cliente = RestClient.builder().baseUrl(url).requestFactory(fabrica).build();
        this.emisor = emisor;
    }

    @Override
    public boolean disponible() {
        return true;
    }

    @Override
    public void crearPrimerLocal(UUID altaId, long negocioId, String nombreLocal, boolean controlaLotes, List<String> categorias) {
        Map<String, Object> cuerpo = Map.of("altaId", altaId.toString(), "negocioId", negocioId, "nombreLocal", nombreLocal,
                "controlaLotes", controlaLotes, "categorias", categorias);
        try {
            cliente.post().uri("/internal/altas").header("X-Token-Servicio", emisor.emitir("inventario", List.of("altas")))
                    .contentType(MediaType.APPLICATION_JSON).body(cuerpo).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
    }

    @Override
    public ImpactoTarifa impactoDeTarifa(long tarifaId) {
        try {
            return cliente.post().uri("/internal/iva/impacto").header("X-Token-Servicio", emisor.emitir("inventario", List.of("iva-impacto")))
                    .contentType(MediaType.APPLICATION_JSON).body(Map.of("tarifaId", tarifaId)).retrieve().body(ImpactoTarifa.class);
        } catch (RestClientException e) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
    }
}
