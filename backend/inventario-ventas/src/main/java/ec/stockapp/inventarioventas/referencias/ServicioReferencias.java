package ec.stockapp.inventarioventas.referencias;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.kerneldatos.consumo.ConsumidorIdempotente;
import java.sql.Date;
import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Copia local de las tarifas de IVA (BE-47), alimentada por los eventos de plataforma. Cada evento lleva la tarifa
 * completa y su versión: se guarda la más alta y un evento repetido o atrasado no cambia nada.
 */
@Service
public class ServicioReferencias {

    private static final String CONSUMIDOR = "inventario-tarifas";

    private final JdbcClient jdbc;
    private final ConsumidorIdempotente consumidor;
    private final JsonMapper json;

    public ServicioReferencias(JdbcClient jdbc, ConsumidorIdempotente consumidor, JsonMapper json) {
        this.jdbc = jdbc;
        this.consumidor = consumidor;
        this.json = json;
    }

    /** @return si el evento se aplicó ahora (falso si ya se había procesado) */
    @Transactional
    public boolean aplicarTarifa(SobreEvento evento) {
        return consumidor.procesar(CONSUMIDOR, evento.id(), () -> {
            JsonNode d = json.readTree(evento.datos());
            long id = d.get("id").asLong();
            boolean activa = d.get("activa").asBoolean();
            JsonNode reemplazo = d.get("reemplazadaPor");
            Long reemplazadaPor = reemplazo == null || reemplazo.isNull() ? null : reemplazo.asLong();
            jdbc.sql("""
                    INSERT INTO tarifa_iva_ref (id, nombre, clase, porcentaje, rige_desde, activa, reemplazada_por, version_objeto)
                    VALUES (:id, :nombre, :clase, :pct, :desde, :activa, :reemplazo, :v)
                    ON CONFLICT (id) DO UPDATE SET nombre = EXCLUDED.nombre, clase = EXCLUDED.clase, porcentaje = EXCLUDED.porcentaje,
                           rige_desde = EXCLUDED.rige_desde, activa = EXCLUDED.activa, reemplazada_por = EXCLUDED.reemplazada_por,
                           version_objeto = EXCLUDED.version_objeto
                    WHERE tarifa_iva_ref.version_objeto < EXCLUDED.version_objeto
                    """).param("id", id).param("nombre", d.get("nombre").asString()).param("clase", d.get("clase").asString())
                    .param("pct", d.get("porcentaje").decimalValue()).param("desde", Date.valueOf(LocalDate.parse(d.get("rigeDesde").asString())))
                    .param("activa", activa).param("reemplazo", reemplazadaPor).param("v", evento.versionObjeto()).update();
            if (!activa && reemplazadaPor != null) {
                // Regla 23: los productos pasan a la tarifa reemplazante con el mismo precio sin IVA; el precio final se recalcula al leer.
                // Es un cambio de todos los negocios a la vez, por eso no lleva negocio_id.
                jdbc.sql("UPDATE producto SET tarifa_iva_id = :nueva, version_objeto = version_objeto + 1 WHERE tarifa_iva_id = :vieja")
                        .param("nueva", reemplazadaPor).param("vieja", id).update();
            }
        });
    }

    /** Copia local de las formas de pago de la plataforma; gana la versión más alta. */
    @Transactional
    public boolean aplicarFormaPago(SobreEvento evento) {
        return consumidor.procesar("inventario-formas-pago", evento.id(), () -> {
            JsonNode d = json.readTree(evento.datos());
            jdbc.sql("""
                    INSERT INTO forma_pago_ref (id, nombre, activa, version_objeto) VALUES (:id, :nombre, :activa, :v)
                    ON CONFLICT (id) DO UPDATE SET nombre = EXCLUDED.nombre, activa = EXCLUDED.activa, version_objeto = EXCLUDED.version_objeto
                    WHERE forma_pago_ref.version_objeto < EXCLUDED.version_objeto
                    """).param("id", d.get("id").asLong()).param("nombre", d.get("nombre").asString()).param("activa", d.get("activa").asBoolean())
                    .param("v", evento.versionObjeto()).update();
        });
    }

    public record FormaPago(long id, String nombre) {
    }

    /** Formas de pago activas del catálogo global (RF-61), para elegir al vender. */
    @Transactional(readOnly = true)
    public java.util.List<FormaPago> formasDePagoActivas() {
        return jdbc.sql("SELECT id, nombre FROM forma_pago_ref WHERE activa ORDER BY id").query((rs, i) -> new FormaPago(rs.getLong(1), rs.getString(2))).list();
    }

    public record ImpactoTarifa(long productos, long negocios, java.util.List<Long> negocioIds) {
    }

    /** Cuántos productos vivos y cuántos negocios usan la tarifa (vista previa de AD-51); no distingue negocios en estado alguno. */
    @Transactional(readOnly = true)
    public ImpactoTarifa impacto(long tarifaId) {
        long productos = jdbc.sql("SELECT count(*) FROM producto WHERE tarifa_iva_id = :t AND NOT eliminado").param("t", tarifaId).query(Long.class).single();
        var ids = jdbc.sql("SELECT DISTINCT negocio_id FROM producto WHERE tarifa_iva_id = :t AND NOT eliminado ORDER BY negocio_id LIMIT 5000")
                .param("t", tarifaId).query(Long.class).list();
        long negocios = jdbc.sql("SELECT count(DISTINCT negocio_id) FROM producto WHERE tarifa_iva_id = :t AND NOT eliminado").param("t", tarifaId).query(Long.class).single();
        return new ImpactoTarifa(productos, negocios, ids);
    }
}
