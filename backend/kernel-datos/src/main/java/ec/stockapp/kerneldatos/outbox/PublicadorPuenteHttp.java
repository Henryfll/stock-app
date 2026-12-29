package ec.stockapp.kerneldatos.outbox;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * Entrega por HTTP a cada destino que reciba el tipo del evento. Si alguno falla lanza excepción y el relevo
 * reintenta el evento completo: los consumidores son idempotentes por id del evento, así que repetir es inocuo.
 */
public class PublicadorPuenteHttp implements PublicadorDeEventos {

    private final PropiedadesPuente propiedades;
    private final EmisorTokenServicio emisor;
    private final JsonMapper json;
    private final HttpClient cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    public PublicadorPuenteHttp(PropiedadesPuente propiedades, EmisorTokenServicio emisor, JsonMapper json) {
        this.propiedades = propiedades;
        this.emisor = emisor;
        this.json = json;
    }

    @Override
    public void publicar(SobreEvento evento) {
        String cuerpo = json.writeValueAsString(evento);
        for (PropiedadesPuente.Destino d : propiedades.destinos()) {
            if (d.recibe(evento.tipo())) {
                entregar(d, cuerpo);
            }
        }
    }

    private void entregar(PropiedadesPuente.Destino d, String cuerpo) {
        HttpRequest peticion = HttpRequest.newBuilder(URI.create(d.url())).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .header("X-Token-Servicio", emisor.emitir(d.audiencia(), List.of(d.operacion())))
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build();
        try {
            HttpResponse<Void> respuesta = cliente.send(peticion, HttpResponse.BodyHandlers.discarding());
            if (respuesta.statusCode() / 100 != 2) {
                throw new IllegalStateException("El destino " + d.audiencia() + " respondió " + respuesta.statusCode());
            }
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo entregar a " + d.audiencia(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Entrega interrumpida", e);
        }
    }
}
