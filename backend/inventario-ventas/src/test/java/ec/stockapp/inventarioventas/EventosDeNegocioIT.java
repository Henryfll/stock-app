package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Los eventos para la fase 2 (facturación, alertas) se publican desde el MVP aunque nadie los consuma todavía. */
class EventosDeNegocioIT extends BaseCatalogoIT {

    private List<String> tipos() {
        return jdbc.sql("SELECT tipo FROM evento_salida WHERE tipo IN ('MovimientoRegistrado', 'VentaRegistrada', 'VentaAnulada') ORDER BY creado_en, tipo").query(String.class).list();
    }

    @Test
    void cadaMovimientoLaVentaYSuAnulacionQuedanEnLaBandeja() {
        long p = producto(dueno(), "Con eventos", "2.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        assertThat(tipos()).containsExactly("MovimientoRegistrado");

        var venta = venta(vendedor(local1()), local1(), lv(p, 2));
        assertThat(venta.estado()).isEqualTo(201);
        assertThat(tipos()).containsExactlyInAnyOrder("MovimientoRegistrado", "MovimientoRegistrado", "VentaRegistrada");
        String datos = jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'VentaRegistrada'").query(String.class).single();
        assertThat(datos).contains("\"ventaId\"").contains("\"total\"").contains("\"lineas\"").contains("\"productoId\"");

        long id = venta.cuerpo().get("id").asLong();
        assertThat(anular(dueno(), id, "error de digitación").estado()).isEqualTo(201);
        assertThat(tipos()).hasSize(5).contains("VentaAnulada");
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE tipo = 'MovimientoRegistrado' AND datos->>'tipo' = 'ANULACION_VENTA'").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT negocio_id FROM evento_salida WHERE tipo = 'VentaAnulada'").query(Long.class).single()).isEqualTo(NEGOCIO);
    }

    @Test
    void unaVentaRechazadaNoPublicaNada() {
        long p = producto(dueno(), "Sin stock", "2.00", 1);
        jdbc.sql("DELETE FROM evento_salida").update();
        assertThat(venta(vendedor(local1()), local1(), lv(p, 5)).estado()).isEqualTo(409);
        assertThat(tipos()).isEmpty();
    }
}
