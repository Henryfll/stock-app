package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

/** Venta: cálculo, congelado de precio y costo, descuento atómico, idempotencia, consecutivo y permisos. */
@SuppressWarnings("unchecked")
class VentasIT extends BaseCatalogoIT {

    @Test
    void unaVentaCalculaIvaPorLineaYDescuentaElStock() {
        long p = producto(dueno(), "Arroz", "10.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "4.00"));

        Respuesta r = venta(dueno(), local1(), lv(p, 2));
        assertThat(r.estado()).isEqualTo(201);
        var v = r.cuerpo();
        assertThat(v.get("numero").asLong()).isEqualTo(1);
        assertThat(v.get("subtotal").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(v.get("iva").decimalValue()).isEqualByComparingTo("3.00");
        assertThat(v.get("total").decimalValue()).isEqualByComparingTo("23.00");
        assertThat(v.get("formaPago").asString()).isEqualTo("Efectivo");
        assertThat(v.get("aviso").asString()).contains("no reemplaza la factura");
        var linea = v.get("lineas").get(0);
        assertThat(linea.get("tarifaPorcentaje").decimalValue()).as("la tarifa aplicada queda guardada").isEqualByComparingTo("15.00");
        assertThat(linea.get("costo").decimalValue()).as("costo congelado: 2 × 4,00").isEqualByComparingTo("8.00");
        assertThat(linea.get("utilidad").decimalValue()).isEqualByComparingTo("12.00");
        assertThat(v.get("utilidad").decimalValue()).isEqualByComparingTo("12.00");
        assertThat(saldo(p, local1())).isEqualByComparingTo("8");
        assertThat(promedio(p)).isEqualByComparingTo("4.00");
        assertThat(venta(dueno(), local1(), lv(p, 1)).cuerpo().get("numero").asLong()).as("consecutivo").isEqualTo(2);
        cuadra();
    }

    @Test
    void descuentoPorLineaYElIvaSobreLoYaDescontado() {
        long p = producto(dueno(), "Dulce", "0.99", 1);
        long q = producto(dueno(), "Pan", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "0.50"), linea(q, 10, "5.00"));
        var v = venta(dueno(), local1(), lv(p, 3, "PORCENTAJE", 10), lv(q, 2, "MONTO", 5)).cuerpo();

        var dulce = v.get("lineas").get(0);
        assertThat(dulce.get("descuento").decimalValue()).isEqualByComparingTo("0.30");
        assertThat(dulce.get("base").decimalValue()).isEqualByComparingTo("2.67");
        assertThat(dulce.get("iva").decimalValue()).isEqualByComparingTo("0.40");
        var pan = v.get("lineas").get(1);
        assertThat(pan.get("base").decimalValue()).isEqualByComparingTo("15.00");
        assertThat(pan.get("iva").decimalValue()).as("tarifa 0 %").isEqualByComparingTo("0.00");
        assertThat(v.get("subtotal").decimalValue()).isEqualByComparingTo("17.67");
        assertThat(v.get("descuento").decimalValue()).isEqualByComparingTo("5.30");
        assertThat(v.get("total").decimalValue()).as("suma de líneas ya redondeadas").isEqualByComparingTo("18.07");
    }

    @Test
    void elPrecioYElCostoQuedanCongeladosAunqueCambienDespues() {
        long p = producto(dueno(), "Congelado", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "4.00"));
        long id = venta(dueno(), local1(), lv(p, 1)).cuerpo().get("id").asLong();

        http.put("/api/v1/productos/" + p, dueno(), Map.of("precioSinIva", new BigDecimal("99.00")));
        entrada(dueno(), local1(), linea(p, 10, "8.00"));
        var linea = http.get("/api/v1/ventas/" + id, dueno()).cuerpo().get("lineas").get(0);
        assertThat(linea.get("precioSinIva").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(linea.get("costo").decimalValue()).isEqualByComparingTo("4.00");
    }

    @Test
    void sinCostoLaUtilidadNoEstaDisponibleYNoSeSuma() {
        long conCosto = producto(dueno(), "Con costo", "10.00", 2);
        long sinCosto = producto(dueno(), "Sin costo", "10.00", 2);
        entrada(dueno(), local1(), linea(conCosto, 5, "4.00"), linea(sinCosto, 5));
        var v = venta(dueno(), local1(), lv(conCosto, 1), lv(sinCosto, 1)).cuerpo();
        assertThat(v.get("lineas").get(0).get("utilidad").decimalValue()).isEqualByComparingTo("6.00");
        assertThat(v.get("lineas").get(1).has("utilidad")).isFalse();
        assertThat(v.get("lineas").get(1).has("costo")).isFalse();
        assertThat(v.get("utilidad").decimalValue()).as("solo suma lo que tiene costo").isEqualByComparingTo("6.00");
    }

    @Test
    void quienNoVeCostosNoRecibeCostoNiUtilidad() {
        long p = producto(dueno(), "Reservado", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 5, "4.00"));
        String vendedor = vendedor(local1());
        var v = venta(vendedor, local1(), lv(p, 1)).cuerpo();
        assertThat(v.has("costo")).isFalse();
        assertThat(v.has("utilidad")).isFalse();
        assertThat(v.get("lineas").get(0).has("costo")).isFalse();
        assertThat(http.get("/api/v1/ventas/" + v.get("id").asLong(), vendedor).cuerpo().get("lineas").get(0).has("utilidad")).isFalse();
    }

    @Test
    void sePideConfirmarCuandoElPrecioQuedaBajoElCostoSinBloquear() {
        long p = producto(dueno(), "Barato", "3.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "5.00"));
        String op = op();
        Map<String, Object> cuerpo = new HashMap<>(Map.of("operacionId", op, "localId", local1(), "formaPagoId", 1, "lineas", List.of(lv(p, 1))));
        Respuesta aviso = http.post("/api/v1/ventas", dueno(), cuerpo);
        assertThat(aviso.estado()).isEqualTo(409);
        assertThat(aviso.codigo()).isEqualTo("PRECIO_BAJO_COSTO");
        assertThat(saldo(p, local1())).as("no guardó nada").isEqualByComparingTo("10");
        assertThat(jdbc.sql("SELECT count(*) FROM venta").query(Long.class).single()).isZero();

        cuerpo.put("confirmaPrecioBajoCosto", true);
        Respuesta ok = http.post("/api/v1/ventas", dueno(), cuerpo);
        assertThat(ok.estado()).as("misma operación, ahora confirmada").isEqualTo(201);
        assertThat(ok.cuerpo().get("utilidad").decimalValue()).isEqualByComparingTo("-2.00");
        assertThat(saldo(p, local1())).isEqualByComparingTo("9");
        // Un descuento que deja el precio bajo el costo también avisa.
        long q = producto(dueno(), "Con descuento", "10.00", 2);
        entrada(dueno(), local1(), linea(q, 10, "5.00"));
        assertThat(venta(dueno(), local1(), lv(q, 1, "PORCENTAJE", 60)).codigo()).isEqualTo("PRECIO_BAJO_COSTO");
    }

    @Test
    void siUnaLineaNoTieneStockNoSeGuardaNadaNiSeConsumeElNumero() {
        long a = producto(dueno(), "Hay", "5.00", 2);
        long b = producto(dueno(), "Casi no hay", "5.00", 2);
        entrada(dueno(), local1(), linea(a, 5, "1.00"), linea(b, 1, "1.00"));
        Respuesta r = venta(dueno(), local1(), lv(a, 2), lv(b, 2));
        assertThat(r.estado()).isEqualTo(409);
        assertThat(r.codigo()).isEqualTo("STOCK_INSUFICIENTE");
        assertThat(r.cuerpo().get("productoId").asLong()).as("la app marca la línea afectada").isEqualTo(b);
        assertThat(r.cuerpo().get("disponible").decimalValue()).as("y muestra lo que sí hay").isEqualByComparingTo("1");
        assertThat(saldo(a, local1())).isEqualByComparingTo("5");
        assertThat(saldo(b, local1())).isEqualByComparingTo("1");
        assertThat(jdbc.sql("SELECT count(*) FROM documento WHERE tipo = 'VENTA'").query(Long.class).single()).isZero();
        assertThat(venta(dueno(), local1(), lv(a, 1)).cuerpo().get("numero").asLong()).as("sin saltos en la numeración").isEqualTo(1);
    }

    @Test
    void ventaEnPresentacionDescuentaUnidadesBaseYUsaSuPrecio() {
        long p = producto(dueno(), "Arroz", "0.50", 2);
        long quintal = http.post("/api/v1/productos/" + p + "/presentaciones", dueno(), Map.of("nombre", "Quintal", "equivalencia", 100)).cuerpo().get("presentaciones").get(0).get("id").asLong();
        entrada(dueno(), local1(), linea(p, 300, "0.30"));
        Map<String, Object> l = lv(p, 2);
        l.put("presentacionId", quintal);
        var v = venta(dueno(), local1(), l).cuerpo();
        assertThat(v.get("lineas").get(0).get("precioSinIva").decimalValue()).as("0,50 × 100").isEqualByComparingTo("50.00");
        assertThat(v.get("total").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(v.get("lineas").get(0).get("cantidadBase").decimalValue()).isEqualByComparingTo("200");
        assertThat(saldo(p, local1())).isEqualByComparingTo("100");
        assertThat(v.get("lineas").get(0).get("costo").decimalValue()).isEqualByComparingTo("60.00");
    }

    @Test
    void unReintentoDevuelveLaVentaOriginalSinDuplicarNada() throws Exception {
        long p = producto(dueno(), "Idempotente", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        Map<String, Object> cuerpo = Map.of("operacionId", op(), "localId", local1(), "formaPagoId", 1, "lineas", List.of(lv(p, 1)));
        String token = dueno();
        var pool = Executors.newFixedThreadPool(16);
        List<java.util.concurrent.Future<Respuesta>> f = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            f.add(pool.submit(() -> http.post("/api/v1/ventas", token, cuerpo)));
        }
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (var x : f) {
            assertThat(x.get().estado()).isEqualTo(201);
            ids.add(x.get().cuerpo().get("id").asLong());
        }
        pool.shutdown();
        assertThat(ids).hasSize(1);
        assertThat(saldo(p, local1())).isEqualByComparingTo("9");
        assertThat(jdbc.sql("SELECT ultima_venta FROM contador_negocio").query(Long.class).single()).isEqualTo(1);
        Respuesta otroTipo = http.post("/api/v1/bajas", dueno(), Map.of("operacionId", cuerpo.get("operacionId"), "localId", local1(), "motivo", "x", "lineas", List.of(linea(p, 1))));
        assertThat(otroTipo.estado()).isEqualTo(409);
    }

    @Test
    void ventasSimultaneasDeLasUltimasUnidadesNuncaSobrevendenYLaNumeracionNoTieneHuecos() throws Exception {
        long p = producto(dueno(), "Escaso", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        String token = dueno();
        long local = local1();
        List<Callable<Respuesta>> tareas = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            tareas.add(() -> venta(token, local, lv(p, 1)));
        }
        var pool = Executors.newFixedThreadPool(12);
        List<Respuesta> rs = new ArrayList<>();
        for (var f : pool.invokeAll(tareas)) {
            rs.add(f.get());
        }
        pool.shutdown();
        assertThat(rs.stream().filter(r -> r.estado() == 201).count()).isEqualTo(5);
        assertThat(rs.stream().filter(r -> r.estado() == 409 && "STOCK_INSUFICIENTE".equals(r.codigo())).count()).isEqualTo(20);
        assertThat(saldo(p, local1())).isZero();
        assertThat(jdbc.sql("SELECT string_agg(numero::text, ',' ORDER BY numero) FROM venta").query(String.class).single()).isEqualTo("1,2,3,4,5");
        cuadra();
    }

    @Test
    void laVentaValidaFormaDePagoClienteLocalYPermiso() {
        long p = producto(dueno(), "Validado", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        Map<String, Object> base = Map.of("operacionId", "x", "localId", local1(), "lineas", List.of(lv(p, 1)));
        java.util.function.Function<Map<String, Object>, Respuesta> enviar = extra -> {
            var c = new HashMap<>(base);
            c.put("operacionId", op());
            c.putAll(extra);
            return http.post("/api/v1/ventas", dueno(), c);
        };
        assertThat(enviar.apply(Map.of()).estado()).as("sin forma de pago").isEqualTo(400);
        assertThat(enviar.apply(Map.of("formaPagoId", 99)).estado()).isEqualTo(400);
        assertThat(enviar.apply(Map.of("formaPagoId", 3)).estado()).as("forma de pago desactivada").isEqualTo(400);
        assertThat(enviar.apply(Map.of("formaPagoId", 1, "clienteId", 999)).estado()).isEqualTo(404);
        assertThat(enviar.apply(Map.of("formaPagoId", 1, "lineas", List.of())).estado()).isEqualTo(400);
        assertThat(enviar.apply(Map.of("formaPagoId", 1, "lineas", List.of(lv(p, 0)))).estado()).isEqualTo(400);
        assertThat(enviar.apply(Map.of("formaPagoId", 1, "lineas", List.of(lv(p, 1, "MONTO", 9)))).estado()).as("descuento mayor que la línea").isEqualTo(400);
        assertThat(enviar.apply(Map.of("formaPagoId", 1, "lineas", List.of(lv(p, 1, "PORCENTAJE", 101)))).estado()).isEqualTo(400);
        assertThat(enviar.apply(Map.of("formaPagoId", 1, "lineas", List.of(lv(777, 1)))).estado()).isEqualTo(404);
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");

        long otro = local2();
        String empleado = vendedor(otro);
        assertThat(venta(empleado, local1(), lv(p, 1)).estado()).as("local no asignado").isEqualTo(403);
        assertThat(venta(con(NEGOCIO, "VER_STOCK"), local1(), lv(p, 1)).estado()).as("sin permiso de vender").isEqualTo(403);
    }

    @Test
    void unProductoSinTarifaVigenteNoSeVende() {
        long p = producto(dueno(), "Tarifa", "5.00", 1);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        jdbc.sql("UPDATE tarifa_iva_ref SET activa = false WHERE id = 1").update();
        assertThat(venta(dueno(), local1(), lv(p, 1)).estado()).isEqualTo(400);
        assertThat(saldo(p, local1())).isEqualByComparingTo("5");
    }

    @Test
    void unEmpleadoVeSoloSusVentasYQuienTieneElPermisoVeTodas() {
        long p = producto(dueno(), "Historial", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 20, "1.00"));
        String ana = vendedor(501, local1());
        String luis = vendedor(502, local1());
        long deAna = venta(ana, local1(), lv(p, 1)).cuerpo().get("id").asLong();
        long deLuis = venta(luis, local1(), lv(p, 2)).cuerpo().get("id").asLong();

        assertThat(http.get("/api/v1/ventas", ana).cuerpo().get("items").findValues("id").stream().map(n -> n.asLong()).toList()).containsExactly(deAna);
        assertThat(http.get("/api/v1/ventas/" + deLuis, ana).estado()).as("la de otro vendedor no existe para ella").isEqualTo(404);
        assertThat(http.get("/api/v1/ventas/" + deAna, ana).estado()).isEqualTo(200);
        assertThat(http.get("/api/v1/ventas?vendedorId=502", ana).cuerpo().get("items").findValues("id").stream().map(n -> n.asLong()).toList()).as("el filtro no amplía su alcance").containsExactly(deAna);
        assertThat(http.get("/api/v1/ventas", dueno()).cuerpo().get("items")).hasSize(2);
        assertThat(http.get("/api/v1/ventas?vendedorId=502", dueno()).cuerpo().get("items")).hasSize(1);
        assertThat(http.get("/api/v1/ventas", con(NEGOCIO, "VER_STOCK")).estado()).isEqualTo(403);
        assertThat(http.get("/api/v1/ventas", http.usuarioDeCuenta(503, NEGOCIO, false, Set.of("VER_TODAS_LAS_VENTAS"), Set.of(local1()))).cuerpo().get("items")).hasSize(2);
        String otroLocal = http.usuarioDeCuenta(504, NEGOCIO, false, Set.of("VER_TODAS_LAS_VENTAS"), Set.of(local2()));
        assertThat(http.get("/api/v1/ventas", otroLocal).cuerpo().get("items")).as("solo los locales que tiene asignados").isEmpty();
    }

    @Test
    void elHistorialFiltraPorProductoNumeroYPagina() {
        long a = producto(dueno(), "Producto A", "5.00", 2);
        long b = producto(dueno(), "Producto B", "5.00", 2);
        entrada(dueno(), local1(), linea(a, 20, "1.00"), linea(b, 20, "1.00"));
        for (int i = 0; i < 3; i++) {
            venta(dueno(), local1(), lv(a, 1));
        }
        venta(dueno(), local1(), lv(b, 1));
        assertThat(http.get("/api/v1/ventas?productoId=" + b, dueno()).cuerpo().get("items")).hasSize(1);
        assertThat(http.get("/api/v1/ventas?numero=2", dueno()).cuerpo().get("items").get(0).get("numero").asLong()).isEqualTo(2);
        var p1 = http.get("/api/v1/ventas?limite=3", dueno()).cuerpo();
        assertThat(p1.get("items")).hasSize(3);
        var p2 = http.get("/api/v1/ventas?limite=3&cursor=" + p1.get("siguiente").asLong(), dueno()).cuerpo();
        assertThat(p2.get("items")).hasSize(1);
        assertThat(p2.has("siguiente")).isFalse();
        String hoy = java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil")).toString();
        assertThat(http.get("/api/v1/ventas?desde=" + hoy + "&hasta=" + hoy, dueno()).cuerpo().get("items")).hasSize(4);
        assertThat(http.get("/api/v1/ventas?hasta=2000-01-01", dueno()).cuerpo().get("items")).isEmpty();
    }

    @Test
    void ningunNegocioVeNiVendeConDatosDeOtro() {
        long p = producto(dueno(), "Mío", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        long id = venta(dueno(), local1(), lv(p, 1)).cuerpo().get("id").asLong();
        String ajeno = dueno(OTRO);
        long localAjeno = jdbc.sql("SELECT min(id) FROM local WHERE negocio_id = 2").query(Long.class).single();

        assertThat(http.get("/api/v1/ventas/" + id, ajeno).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/ventas", ajeno).cuerpo().get("items")).isEmpty();
        assertThat(venta(ajeno, localAjeno, lv(p, 1)).estado()).as("producto de otro negocio").isEqualTo(404);
        assertThat(venta(ajeno, local1(), lv(producto(ajeno, "Suyo", "1.00", 2), 1)).estado()).as("local de otro negocio").isEqualTo(404);
        assertThat(anular(ajeno, id, "x").estado()).isEqualTo(404);
        assertThat(devolver(ajeno, id, true, null, ld(1, 1)).estado()).isEqualTo(404);
    }

    @Test
    void lasTablasDeVentaSonDeSoloInsercion() {
        long p = producto(dueno(), "Fija", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        venta(dueno(), local1(), lv(p, 1));
        for (String sql : List.of("UPDATE venta SET total = 0", "DELETE FROM venta", "TRUNCATE venta", "UPDATE venta_linea SET base = 0", "DELETE FROM venta_linea")) {
            try {
                jdbc.sql(sql).update();
                throw new AssertionError("Se aceptó: " + sql);
            } catch (org.springframework.dao.DataAccessException esperado) {
                // la base lo rechaza
            }
        }
    }

    @Test
    void laFormaDePagoSeActualizaPorEventos() {
        var evento = ec.stockapp.contratos.eventos.SobreEvento.nuevo("FormaPagoCambiada", null, java.time.Instant.now(), 5, "{\"id\":7,\"nombre\":\"Tarjeta\",\"activa\":true}");
        assertThat(http.interno("/internal/eventos", http.servicio("eventos"), evento).cuerpo().get("aplicado").asBoolean()).isTrue();
        assertThat(http.interno("/internal/eventos", http.servicio("eventos"), evento).cuerpo().get("aplicado").asBoolean()).isFalse();
        var vieja = ec.stockapp.contratos.eventos.SobreEvento.nuevo("FormaPagoCambiada", null, java.time.Instant.now(), 2, "{\"id\":7,\"nombre\":\"Vieja\",\"activa\":false}");
        http.interno("/internal/eventos", http.servicio("eventos"), vieja);
        assertThat(jdbc.sql("SELECT nombre FROM forma_pago_ref WHERE id = 7").query(String.class).single()).as("gana la versión más alta").isEqualTo("Tarjeta");
        long p = producto(dueno(), "Con tarjeta", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        assertThat(http.post("/api/v1/ventas", dueno(), Map.of("operacionId", op(), "localId", local1(), "formaPagoId", 7, "lineas", List.of(lv(p, 1)))).estado()).isEqualTo(201);
    }

    @Test
    void laListaDeFormasDePagoSoloTraeLasActivas() {
        var r = http.get("/api/v1/formas-pago", vendedor(local1()));
        assertThat(r.estado()).isEqualTo(200);
        assertThat(r.cuerpo().size()).isEqualTo(2);
        assertThat(r.cuerpo().get(0).get("nombre").asString()).isEqualTo("Efectivo");
        assertThat(http.get("/api/v1/formas-pago", null).estado()).isEqualTo(401);
    }
}
