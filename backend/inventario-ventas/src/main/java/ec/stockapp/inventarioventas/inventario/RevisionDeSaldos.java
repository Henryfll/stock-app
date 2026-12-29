package ec.stockapp.inventarioventas.inventario;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Revisión nocturna (BE-69): compara cada saldo con la suma de su kárdex y el costo del producto con la suma de sus saldos. No
 * corrige nada: una diferencia es un defecto que se investiga, así que queda en el registro, en el log y en una métrica.
 */
@Component
public class RevisionDeSaldos {

    private static final Logger LOG = LoggerFactory.getLogger(RevisionDeSaldos.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final AtomicInteger ultimaCantidad = new AtomicInteger();

    public RevisionDeSaldos(JdbcClient jdbc, TransactionTemplate tx, JsonMapper json, MeterRegistry metricas) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
        metricas.gauge("stockapp.saldos.diferencias", ultimaCantidad);
    }

    /** Cada noche, a las 3:00 de Ecuador; con varias réplicas solo una la ejecuta (bloqueo consultivo). */
    @Scheduled(cron = "${stockapp.revision-saldos.cron:0 0 3 * * *}", zone = "America/Guayaquil")
    public void programada() {
        revisar();
    }

    /** @return las diferencias encontradas; vacío si todo coincide, o si otra réplica ya está revisando */
    public List<Map<String, Object>> revisar() {
        return tx.execute(e -> {
            if (Boolean.FALSE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(hashtext('revision-saldos'))").query(Boolean.class).single())) {
                return List.<Map<String, Object>>of();
            }
            List<Map<String, Object>> diferencias = new java.util.ArrayList<>();
            diferencias.addAll(jdbc.sql("""
                    SELECT 'SALDO_VS_KARDEX' AS clase, s.negocio_id, s.producto_id, s.local_id, s.lote_id, s.cantidad AS saldo, coalesce(k.suma, 0) AS kardex
                    FROM saldo s LEFT JOIN (SELECT negocio_id, producto_id, local_id, lote_id, sum(cantidad) AS suma FROM movimiento_kardex GROUP BY 1, 2, 3, 4) k
                      ON k.negocio_id = s.negocio_id AND k.producto_id = s.producto_id AND k.local_id = s.local_id AND k.lote_id = s.lote_id
                    WHERE s.cantidad <> coalesce(k.suma, 0)
                    UNION ALL
                    SELECT 'KARDEX_SIN_SALDO', k.negocio_id, k.producto_id, k.local_id, k.lote_id, 0, k.suma
                    FROM (SELECT negocio_id, producto_id, local_id, lote_id, sum(cantidad) AS suma FROM movimiento_kardex GROUP BY 1, 2, 3, 4) k
                    WHERE k.suma <> 0 AND NOT EXISTS (SELECT 1 FROM saldo s WHERE s.negocio_id = k.negocio_id AND s.local_id = k.local_id AND s.lote_id = k.lote_id)
                    """).query().listOfRows());
            diferencias.addAll(jdbc.sql("""
                    SELECT 'COSTO_VS_SALDOS' AS clase, c.negocio_id, c.producto_id, NULL::bigint AS local_id, NULL::bigint AS lote_id, c.cantidad_total AS saldo,
                           coalesce(s.suma, 0) AS kardex
                    FROM producto_costo c LEFT JOIN (SELECT negocio_id, producto_id, sum(cantidad) AS suma FROM saldo GROUP BY 1, 2) s
                      ON s.negocio_id = c.negocio_id AND s.producto_id = c.producto_id
                    WHERE c.cantidad_total <> coalesce(s.suma, 0)
                    """).query().listOfRows());
            int negocios = jdbc.sql("SELECT count(DISTINCT negocio_id) FROM saldo").query(Integer.class).single();
            jdbc.sql("INSERT INTO revision_saldos (negocios, diferencias, detalle) VALUES (:n, :d, CAST(:detalle AS jsonb))").param("n", negocios).param("d", diferencias.size())
                    .param("detalle", json.writeValueAsString(diferencias.size() > 100 ? diferencias.subList(0, 100) : diferencias)).update();
            ultimaCantidad.set(diferencias.size());
            if (!diferencias.isEmpty()) {
                LOG.error("Revisión de saldos: {} diferencias entre saldo y kárdex; es un defecto, no se corrige sola. Primeras: {}", diferencias.size(),
                        diferencias.subList(0, Math.min(5, diferencias.size())));
            }
            return diferencias;
        });
    }
}
