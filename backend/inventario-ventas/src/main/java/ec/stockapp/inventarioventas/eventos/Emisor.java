package ec.stockapp.inventarioventas.eventos;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.kerneldatos.outbox.BandejaDeSalida;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Eventos de inventario-ventas por la bandeja de salida; deben llamarse dentro de la transacción del cambio. */
@Component
public class Emisor {

    private final BandejaDeSalida bandeja;
    private final JsonMapper json;
    private final Clock reloj;

    public Emisor(BandejaDeSalida bandeja, JsonMapper json, Clock reloj) {
        this.bandeja = bandeja;
        this.json = json;
        this.reloj = reloj;
    }

    /** Identidad guarda una copia de los locales para limitar a cada usuario a los suyos. */
    public void local(String tipo, long negocioId, long localId, boolean activo, long version) {
        publicar(tipo, negocioId, version, Map.of("localId", localId, "activo", activo));
    }

    /** Registro de acciones del negocio (RF-43): solo identificadores y un resumen, nunca datos sensibles. */
    public void accion(long negocioId, long actorCuentaId, String accion, Map<String, Object> detalle) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("actorCuentaId", actorCuentaId);
        datos.put("accion", accion);
        datos.put("detalle", detalle);
        publicar(TiposEvento.ACCION_REGISTRADA, negocioId, 0, datos);
    }

    /** Eventos de negocio para la fase 2 (facturación, alertas): se publican desde el MVP aunque nadie los consuma todavía. */
    public void negocio(String tipo, long negocioId, Map<String, Object> datos) {
        publicar(tipo, negocioId, 0, datos);
    }

    private void publicar(String tipo, long negocioId, long version, Map<String, Object> datos) {
        bandeja.registrar(SobreEvento.nuevo(tipo, negocioId, reloj.instant(), version, json.writeValueAsString(datos)));
    }
}
