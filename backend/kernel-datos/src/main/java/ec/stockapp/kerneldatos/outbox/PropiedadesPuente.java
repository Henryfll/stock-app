package ec.stockapp.kerneldatos.outbox;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Puente HTTP de eventos, mientras el bus de mensajes no está cableado: entrega cada evento de la bandeja de salida a
 * los servicios interesados con un token de servicio firmado con la clave de este servicio.
 *
 * @param origen       nombre de este servicio en el token ({@code iss: servicio:<origen>})
 * @param clavePrivada PEM de la clave con la que este servicio firma sus llamadas internas
 * @param destinos     a quién se entrega cada tipo de evento
 */
@ConfigurationProperties("stockapp.eventos.puente")
public record PropiedadesPuente(String origen, String clavePrivada, List<Destino> destinos) {

    /**
     * @param tipos     tipos de evento que recibe ({@code *} para todos)
     * @param url       dirección completa del punto de entrada
     * @param audiencia servicio destino, como lo nombra en {@code audiencia-servicio}
     * @param operacion operación que permite el token (la que exige el punto de entrada)
     */
    public record Destino(List<String> tipos, String url, String audiencia, String operacion) {

        boolean recibe(String tipo) {
            return tipos != null && (tipos.contains("*") || tipos.contains(tipo));
        }
    }

    public PropiedadesPuente {
        destinos = destinos == null ? List.of() : List.copyOf(destinos);
    }
}
