package ec.stockapp.auditorianotificaciones.correo;

import ec.stockapp.contratos.eventos.SobreEvento;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cola de correos (sección 9.1). El evento solo encola (idempotente por evento); el envío ocurre aparte, con
 * reintentos de espera creciente. Cuando el correo se envía o se agotan los intentos, se borran los datos
 * (pueden llevar un enlace con secreto) y solo queda la traza.
 */
@Service
public class ColaDeCorreos {

    private static final Logger LOG = LoggerFactory.getLogger(ColaDeCorreos.class);

    private record Fila(long id, String plantilla, String destinatario, String datos, int intentos) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate transaccion;
    private final JsonMapper json;
    private final Clock reloj;
    private final Plantillas plantillas;
    private final EnviadorCorreo enviador;
    private final int maximoIntentos;

    public ColaDeCorreos(JdbcClient jdbc, TransactionTemplate transaccion, JsonMapper json, Clock reloj,
            Plantillas plantillas, EnviadorCorreo enviador,
            @org.springframework.beans.factory.annotation.Value("${stockapp.correo.maximo-intentos:5}") int maximoIntentos) {
        this.jdbc = jdbc;
        this.transaccion = transaccion;
        this.json = json;
        this.reloj = reloj;
        this.plantillas = plantillas;
        this.enviador = enviador;
        this.maximoIntentos = maximoIntentos;
    }

    /** Evento {@code CorreoSolicitado}: {@code {"plantilla":"...","destinatario":"...","datos":{...}}}. */
    public boolean encolar(SobreEvento evento) {
        JsonNode d = json.readTree(evento.datos());
        Integer filas = transaccion.execute(estado -> jdbc.sql("""
                INSERT INTO correo (evento_id, negocio_id, plantilla, destinatario, datos, proximo_intento)
                VALUES (:evento, :negocio, :plantilla, :destinatario, CAST(:datos AS jsonb), :ahora)
                ON CONFLICT (evento_id) DO NOTHING
                """)
                .param("evento", evento.id()).param("negocio", evento.negocioId())
                .param("plantilla", d.get("plantilla").asString()).param("destinatario", d.get("destinatario").asString())
                .param("datos", d.has("datos") ? d.get("datos").toString() : "{}")
                .param("ahora", Timestamp.from(reloj.instant())).update());
        return filas != null && filas > 0;
    }

    /** Envía los correos que ya tocan; devuelve cuántos salieron. Varias instancias no se pisan (SKIP LOCKED). */
    public int enviarPendientes(int lote) {
        Integer enviados = transaccion.execute(estado -> {
            Instant ahora = reloj.instant();
            List<Fila> filas = jdbc.sql("""
                    SELECT id, plantilla, destinatario, datos::text AS datos, intentos FROM correo
                    WHERE estado = 'PENDIENTE' AND proximo_intento <= :ahora
                    ORDER BY proximo_intento, id LIMIT :lote FOR UPDATE SKIP LOCKED
                    """).param("ahora", Timestamp.from(ahora)).param("lote", lote)
                    .query((rs, i) -> new Fila(rs.getLong("id"), rs.getString("plantilla"), rs.getString("destinatario"),
                            rs.getString("datos"), rs.getInt("intentos")))
                    .list();
            int salieron = 0;
            for (Fila f : filas) {
                salieron += procesar(f, ahora) ? 1 : 0;
            }
            return salieron;
        });
        return enviados == null ? 0 : enviados;
    }

    private boolean procesar(Fila f, Instant ahora) {
        Map<String, Object> datos = json.readValue(f.datos(), new TypeReference<Map<String, Object>>() { });
        var mensaje = plantillas.generar(f.plantilla(), datos);
        if (mensaje.isEmpty()) {
            marcarFallido(f.id(), "Plantilla desconocida o con datos incompletos: " + f.plantilla());
            return false;
        }
        try {
            enviador.enviar(f.destinatario(), mensaje.get().asunto(), mensaje.get().cuerpo());
            jdbc.sql("UPDATE correo SET estado = 'ENVIADO', enviado_en = :ahora, intentos = intentos + 1, datos = NULL, ultimo_error = NULL WHERE id = :id")
                    .param("ahora", Timestamp.from(ahora)).param("id", f.id()).update();
            return true;
        } catch (RuntimeException e) {
            int intentos = f.intentos() + 1;
            if (intentos >= maximoIntentos) {
                marcarFallido(f.id(), "Se agotaron los intentos: " + e.getClass().getSimpleName());
            } else {
                Duration espera = Duration.ofMinutes((long) Math.pow(2, intentos)); // 2, 4, 8, 16 minutos
                jdbc.sql("UPDATE correo SET intentos = :i, proximo_intento = :cuando, ultimo_error = :error WHERE id = :id")
                        .param("i", intentos).param("cuando", Timestamp.from(ahora.plus(espera)))
                        .param("error", e.getClass().getSimpleName()).param("id", f.id()).update();
            }
            LOG.warn("No se pudo enviar el correo {} (intento {}): {}", f.id(), intentos, e.getClass().getSimpleName());
            return false;
        }
    }

    private void marcarFallido(long id, String motivo) {
        LOG.error("Correo {} fallido: {}", id, motivo);
        jdbc.sql("UPDATE correo SET estado = 'FALLIDO', datos = NULL, ultimo_error = :m WHERE id = :id")
                .param("m", motivo).param("id", id).update();
    }
}
