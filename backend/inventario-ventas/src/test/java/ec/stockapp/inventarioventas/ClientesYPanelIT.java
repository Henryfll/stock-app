package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

@SuppressWarnings("unchecked")
class ClientesYPanelIT extends BaseCatalogoIT {

    private Respuesta cliente(String token, Map<String, Object> datos) {
        return http.post("/api/v1/clientes", token, datos);
    }

    // ---------- Clientes (BE-79) ----------

    @Test
    void soloElNombreEsObligatorioYLaIdentificacionNoSeRepite() {
        assertThat(cliente(dueno(), Map.of("nombre", "Consumidor frecuente")).estado()).isEqualTo(201);
        Respuesta c = cliente(dueno(), Map.of("nombre", "María Pérez", "tipoIdentificacion", "CEDULA", "identificacion", "1710034065", "correo", "maria@correo.ec", "telefono", "0991234567"));
        assertThat(c.estado()).isEqualTo(201);
        assertThat(c.cuerpo().get("activo").asBoolean()).isTrue();
        assertThat(cliente(dueno(), Map.of("nombre", "Otra María", "tipoIdentificacion", "CEDULA", "identificacion", "1710034065")).estado()).isEqualTo(409);
        assertThat(cliente(dueno(), Map.of("nombre", "")).estado()).isEqualTo(400);
        assertThat(cliente(dueno(), Map.of("nombre", "X", "identificacion", "1710034065")).estado()).as("falta el tipo").isEqualTo(400);
        assertThat(cliente(dueno(), Map.of("nombre", "X", "tipoIdentificacion", "CEDULA", "identificacion", "1710034066")).estado()).as("cédula inválida").isEqualTo(400);
        assertThat(cliente(dueno(), Map.of("nombre", "X", "tipoIdentificacion", "RUC", "identificacion", "123")).estado()).isEqualTo(422);
        assertThat(cliente(dueno(), Map.of("nombre", "X", "tipoIdentificacion", "PASAPORTE", "identificacion", "AB-1")).estado()).isEqualTo(400);
        assertThat(cliente(dueno(), Map.of("nombre", "X", "correo", "no-es-correo")).estado()).isEqualTo(400);
        assertThat(cliente(dueno(), Map.of("nombre", "Turista", "tipoIdentificacion", "PASAPORTE", "identificacion", "XK123456")).estado()).isEqualTo(201);
    }

    @Test
    void laIdentificacionSoloSeRepiteEntreNegociosDistintos() {
        Map<String, Object> d = Map.of("nombre", "Igual", "tipoIdentificacion", "CEDULA", "identificacion", "1710034065");
        assertThat(cliente(dueno(), d).estado()).isEqualTo(201);
        assertThat(cliente(dueno(OTRO), d).estado()).isEqualTo(201);
    }

    @Test
    void sePuedeEditarBuscarYDesactivarSinBorrar() {
        long id = cliente(dueno(), Map.of("nombre", "Ángela Ruiz", "tipoIdentificacion", "CEDULA", "identificacion", "1710034065")).cuerpo().get("id").asLong();
        cliente(dueno(), Map.of("nombre", "Bruno Díaz"));
        assertThat(http.put("/api/v1/clientes/" + id, dueno(), Map.of("nombre", "Ángela Ruiz Mora", "tipoIdentificacion", "CEDULA", "identificacion", "1710034065", "direccion", "Av. Amazonas")).cuerpo()
                .get("direccion").asString()).isEqualTo("Av. Amazonas");
        assertThat(http.get("/api/v1/clientes?q=angela", dueno()).cuerpo().get("items")).hasSize(1);
        assertThat(http.get("/api/v1/clientes?q=1710", dueno()).cuerpo().get("items")).as("por identificación").hasSize(1);
        assertThat(http.get("/api/v1/clientes", dueno()).cuerpo().get("total").asLong()).isEqualTo(2);

        assertThat(http.post("/api/v1/clientes/" + id + "/desactivar", dueno(), null).cuerpo().get("activo").asBoolean()).isFalse();
        assertThat(http.get("/api/v1/clientes?soloActivos=true", dueno()).cuerpo().get("items")).hasSize(1);
        assertThat(http.get("/api/v1/clientes/" + id, dueno()).estado()).as("no se borra").isEqualTo(200);
        assertThat(http.post("/api/v1/clientes/" + id + "/activar", dueno(), null).cuerpo().get("activo").asBoolean()).isTrue();
        assertThat(http.get("/api/v1/clientes/99999", dueno()).estado()).isEqualTo(404);
    }

    @Test
    void laFichaMuestraElHistorialYUnClienteDesactivadoNoCompra() {
        long p = producto(dueno(), "Para cliente", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        long id = cliente(dueno(), Map.of("nombre", "Compradora")).cuerpo().get("id").asLong();
        http.post("/api/v1/ventas", dueno(), Map.of("operacionId", op(), "localId", local1(), "formaPagoId", 2, "clienteId", id, "lineas", List.of(lv(p, 2))));
        var ficha = http.get("/api/v1/clientes/" + id, dueno()).cuerpo();
        assertThat(ficha.get("ventas")).hasSize(1);
        assertThat(ficha.get("ventas").get(0).get("total").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(http.get("/api/v1/ventas?clienteId=" + id, dueno()).cuerpo().get("items").get(0).get("cliente").asString()).isEqualTo("Compradora");

        http.post("/api/v1/clientes/" + id + "/desactivar", dueno(), null);
        Respuesta r = http.post("/api/v1/ventas", dueno(), Map.of("operacionId", op(), "localId", local1(), "formaPagoId", 1, "clienteId", id, "lineas", List.of(lv(p, 1))));
        assertThat(r.estado()).isEqualTo(400);
        assertThat(saldo(p, local1())).isEqualByComparingTo("8");
        assertThat(http.get("/api/v1/clientes/" + id, dueno()).cuerpo().get("ventas")).as("el historial se conserva").hasSize(1);
    }

    @Test
    void losPermisosDeClientesYElAislamientoSeRespetan() {
        long id = cliente(dueno(), Map.of("nombre", "Reservado")).cuerpo().get("id").asLong();
        String vendedor = vendedor(local1());
        assertThat(cliente(vendedor, Map.of("nombre", "Creado por vendedor")).estado()).isEqualTo(201);
        assertThat(http.post("/api/v1/clientes/" + id + "/desactivar", vendedor, null).estado()).as("el vendedor no desactiva").isEqualTo(403);
        assertThat(cliente(con(NEGOCIO, "VER_STOCK"), Map.of("nombre", "X")).estado()).isEqualTo(403);
        assertThat(http.get("/api/v1/clientes", con(NEGOCIO, "VER_STOCK")).estado()).isEqualTo(403);
        assertThat(http.get("/api/v1/clientes/" + id, dueno(OTRO)).estado()).isEqualTo(404);
        assertThat(http.put("/api/v1/clientes/" + id, dueno(OTRO), Map.of("nombre", "Robado")).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/clientes", dueno(OTRO)).cuerpo().get("items")).isEmpty();
    }

    // ---------- Panel (BE-77) ----------

    @Test
    void elPanelCoincideConLosMovimientos() {
        long p = producto(dueno(), "Panel", "10.00", 1);
        long q = producto(dueno(), "Sin costo", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 20, "4.00"), linea(q, 5));
        venta(dueno(), local1(), lv(p, 3)).cuerpo();                    // 30,00 + 4,50 = 34,50; costo 12,00; utilidad 18,00
        var v2 = venta(dueno(), local1(), lv(p, 1), lv(q, 2));          // 10,00 + 1,50 + 20,00 = 31,50; utilidad 6,00 (q sin costo no suma)
        var anulada = venta(dueno(), local1(), lv(p, 2));               // 23,00, se anula
        anular(dueno(), anulada.cuerpo().get("id").asLong(), "Error");
        devolver(dueno(), v2.cuerpo().get("id").asLong(), true, null, ld(v2.cuerpo().get("lineas").get(0).get("id").asLong(), 1)); // devuelve 11,50 al costo 4,00

        var panel = http.get("/api/v1/panel", dueno()).cuerpo();
        assertThat(panel.get("ventas").asLong()).isEqualTo(2);
        assertThat(panel.get("vendido").decimalValue()).isEqualByComparingTo("66.00");
        assertThat(panel.get("anuladas").asLong()).isEqualTo(1);
        assertThat(panel.get("anulado").decimalValue()).isEqualByComparingTo("23.00");
        assertThat(panel.get("devuelto").decimalValue()).isEqualByComparingTo("11.50");
        assertThat(panel.get("neto").decimalValue()).isEqualByComparingTo("54.50");
        assertThat(panel.get("utilidad").decimalValue()).as("18 + 6 − (10 − 4) devueltos").isEqualByComparingTo("18.00");
        assertThat(panel.get("valorInventario").decimalValue()).as("17 unidades de P al promedio 4,00; Q no tiene costo").isEqualByComparingTo("68.00");
        var porLocal = http.get("/api/v1/panel?localId=" + local1(), dueno()).cuerpo();
        assertThat(porLocal.get("vendido").decimalValue()).isEqualByComparingTo("66.00");
        assertThat(http.get("/api/v1/panel?localId=" + local2(), dueno()).cuerpo().get("ventas").asLong()).isZero();
        assertThat(http.get("/api/v1/panel?desde=2000-01-01&hasta=2000-01-02", dueno()).cuerpo().get("vendido").decimalValue()).isEqualByComparingTo("0");
        // Coherencia con el kárdex: lo vendido sale de los movimientos de venta.
        assertThat(jdbc.sql("SELECT -sum(cantidad) FROM movimiento_kardex WHERE tipo = 'VENTA' AND producto_id = :p").param("p", p).query(java.math.BigDecimal.class).single()).isNotNull();
        cuadra();
    }

    @Test
    void elPanelCuentaLosProductosBajoElMinimo() {
        long a = producto(dueno(), "Bajo", "5.00", 2);
        long b = producto(dueno(), "Alto", "5.00", 2);
        entrada(dueno(), local1(), linea(a, 2, "1.00"), linea(b, 50, "1.00"));
        http.put("/api/v1/stock-minimo", dueno(), Map.of("productoId", a, "localId", local1(), "minimo", 5));
        http.put("/api/v1/stock-minimo", dueno(), Map.of("productoId", b, "localId", local1(), "minimo", 5));
        assertThat(http.get("/api/v1/panel", dueno()).cuerpo().get("productosBajoMinimo").asLong()).isEqualTo(1);
    }

    @Test
    void sinPermisosElPanelOcultaCostosYSoloMuestraLoPropioDeHoy() {
        long p = producto(dueno(), "Propio", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 20, "4.00"));
        String ana = vendedor(701, local1());
        venta(ana, local1(), lv(p, 1));
        venta(dueno(), local1(), lv(p, 2));

        var panel = http.get("/api/v1/panel?desde=2000-01-01&hasta=2099-01-01", ana).cuerpo();
        assertThat(panel.get("ventas").asLong()).as("solo lo suyo, del día").isEqualTo(1);
        assertThat(panel.get("vendido").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(panel.has("utilidad")).isFalse();
        assertThat(panel.has("valorInventario")).isFalse();
        var todo = http.get("/api/v1/panel", http.usuarioDeCuenta(702, NEGOCIO, false, Set.of("VER_TODAS_LAS_VENTAS"), Set.of(local1()))).cuerpo();
        assertThat(todo.get("ventas").asLong()).isEqualTo(2);
        assertThat(todo.has("utilidad")).as("sin VER_COSTOS_Y_UTILIDAD").isFalse();
        assertThat(http.get("/api/v1/panel", dueno(OTRO)).cuerpo().get("ventas").asLong()).isZero();
        assertThat(http.get("/api/v1/panel", con(NEGOCIO, "VER_STOCK")).estado()).isEqualTo(403);
    }
}
