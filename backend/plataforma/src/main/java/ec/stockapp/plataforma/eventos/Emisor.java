package ec.stockapp.plataforma.eventos;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.kerneldatos.outbox.BandejaDeSalida;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Eventos de plataforma, siempre dentro de la transacción del cambio (bandeja de salida transaccional). */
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

    /** Devuelve el evento para poder entregarlo de inmediato a identidad tras confirmar la transacción. */
    public SobreEvento estadoNegocio(long negocioId, String estado, long version) {
        return publicar(TiposEvento.NEGOCIO_ESTADO_CAMBIADO, negocioId, version, Map.of("estado", estado));
    }

    public void negocioDadoDeBaja(long negocioId, long version) {
        publicar(TiposEvento.NEGOCIO_DADO_DE_BAJA, negocioId, version, Map.of());
    }

    /** Un catálogo cambió: el evento lleva el objeto completo y su versión, para que el consumidor guarde la más alta. */
    public void catalogo(String tipoEvento, long version, Map<String, Object> objeto) {
        publicar(tipoEvento, null, version, objeto);
    }

    /** Acción de un usuario del negocio en el registro de acciones (RF-43): solo identificadores y un resumen. */
    public void accion(long negocioId, long actorCuentaId, String accion, Map<String, Object> detalle) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("actorCuentaId", actorCuentaId);
        datos.put("accion", accion);
        datos.put("detalle", detalle);
        publicar(TiposEvento.ACCION_REGISTRADA, negocioId, 0, datos);
    }

    public void accionAdmin(long adminCuentaId, Long negocioId, String accion, Map<String, Object> detalle) {
        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("adminCuentaId", adminCuentaId);
        datos.put("accion", accion);
        datos.put("detalle", detalle);
        publicar(TiposEvento.ACCION_ADMIN_REGISTRADA, negocioId, 0, datos);
    }

    /** Pide a auditoria-notificaciones un correo (RF-58): solo plantilla, destinatario y datos no secretos. */
    public void correo(long negocioId, String plantilla, String destinatario, Map<String, Object> datos) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("plantilla", plantilla);
        cuerpo.put("destinatario", destinatario);
        cuerpo.put("datos", datos);
        publicar(TiposEvento.CORREO_SOLICITADO, negocioId, 0, cuerpo);
    }

    private SobreEvento publicar(String tipo, Long negocioId, long version, Map<String, Object> datos) {
        SobreEvento evento = SobreEvento.nuevo(tipo, negocioId, reloj.instant(), version, json.writeValueAsString(datos));
        bandeja.registrar(evento);
        return evento;
    }
}
