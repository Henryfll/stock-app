package ec.stockapp.plataforma.integracion;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class ClienteExportacionHttp implements ClienteExportacion {

    private final Map<String, RestClient> clientes;
    private final EmisorTokenServicio emisor;

    public ClienteExportacionHttp(String identidadUrl, String inventarioUrl, EmisorTokenServicio emisor) {
        this.clientes = Map.of("identidad", crear(identidadUrl), "inventario", crear(inventarioUrl));
        this.emisor = emisor;
    }

    private static RestClient crear(String url) {
        var fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        fabrica.setReadTimeout(Duration.ofSeconds(120));
        return RestClient.builder().baseUrl(url).requestFactory(fabrica).build();
    }

    @Override
    public byte[] parte(String servicio, long negocioId) {
        try {
            byte[] zip = clientes.get(servicio).post().uri("/internal/exportacion").header("X-Token-Servicio", emisor.emitir(servicio, List.of("exportacion")))
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.parseMediaType("application/zip")).body(Map.of("negocioId", negocioId)).retrieve().body(byte[].class);
            if (zip == null || zip.length == 0) {
                throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
            }
            return zip;
        } catch (RestClientException e) {
            throw new ErrorNegocio(CodigoError.SERVICIO_NO_DISPONIBLE);
        }
    }
}
