package ec.stockapp.identidadacceso.eventos;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.kerneldatos.outbox.BandejaDeSalida;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Publica en la bandeja de salida, dentro de la transacción en curso, los eventos de identidad. */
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

    /** Acción para el registro de acciones del negocio (RF-43). Solo lleva identificadores y un resumen. */
    public void accion(Long negocioId, Long actorCuentaId, String accion, Map<String, Object> detalle) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("actorCuentaId", actorCuentaId);
        datos.put("accion", accion);
        datos.put("detalle", detalle);
        registrar(TiposEvento.ACCION_REGISTRADA, negocioId, datos);
    }

    /** Acción del administrador para su registro inalterable (RF-59). */
    public void accionAdmin(Long adminCuentaId, Long negocioId, String accion, Map<String, Object> detalle) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("adminCuentaId", adminCuentaId);
        datos.put("accion", accion);
        datos.put("detalle", detalle);
        registrar(TiposEvento.ACCION_ADMIN_REGISTRADA, negocioId, datos);
    }

    /** Pide a auditoria-notificaciones que envíe un correo (el enlace o la clave nunca se guardan en el evento). */
    public void correo(Long negocioId, String plantilla, String destinatario, Map<String, Object> datos) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("plantilla", plantilla);
        cuerpo.put("destinatario", destinatario);
        cuerpo.put("datos", datos);
        registrar(TiposEvento.CORREO_SOLICITADO, negocioId, cuerpo);
    }

    private void registrar(String tipo, Long negocioId, Map<String, Object> datos) {
        bandeja.registrar(SobreEvento.nuevo(tipo, negocioId, reloj.instant(), 0, json.writeValueAsString(datos)));
    }
}
