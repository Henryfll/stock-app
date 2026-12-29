package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

/** Anulaciones y devoluciones: movimientos inversos al costo congelado, sin tocar el promedio ni la venta original. */
@SuppressWarnings("unchecked")
class AnulacionesYDevolucionesIT extends BaseCatalogoIT {

    private long lineaDe(Respuesta venta, int i) {
        return venta.cuerpo().get("lineas").get(i).get("id").asLong();
    }

    // ---------- Anulación ----------

    @Test
    void anularDevuelveElStockAlCostoCongeladoSinCambiarElPromedio() {
        long p = producto(dueno(), "Anulable", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "2.00"));
        Respuesta v = venta(dueno(), local1(), lv(p, 4));
        entrada(dueno(), local1(), linea(p, 10, "6.00")); // el promedio sube a 4,00 (6 × 2 + 10 × 6) / 16 → ver más abajo
        BigDecimal promedioAntes = promedio(p);

        Respuesta a = anular(dueno(), v.cuerpo().get("id").asLong(), "Error de digitación");
        assertThat(a.estado()).isEqualTo(201);
        assertThat(a.cuerpo().get("anulada").asBoolean()).isTrue();
        assertThat(a.cuerpo().get("motivoAnulacion").asString()).isEqualTo("Error de digitación");
        assertThat(saldo(p, local1())).as("6 + 10 + 4 devueltas").isEqualByComparingTo("20");
        assertThat(promedio(p)).as("el promedio vigente no cambia").isEqualByComparingTo(promedioAntes);
        var inverso = jdbc.sql("SELECT cantidad, valor, revierte_id FROM movimiento_kardex WHERE tipo = 'ANULACION_VENTA'").query((rs, i) -> new Object[] {rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getObject(3)}).single();
        assertThat((BigDecimal) inverso[0]).isEqualByComparingTo("4");
        assertThat((BigDecimal) inverso[1]).as("al costo de la venta: 4 × 2,00, no al promedio de hoy").isEqualByComparingTo("8.00");
        assertThat(inverso[2]).as("apunta al movimiento que revierte").isNotNull();
        assertThat(jdbc.sql("SELECT total FROM venta").query(BigDecimal.class).single()).as("la venta original no se modifica").isEqualByComparingTo("40.00");
        cuadra();
    }

    @Test
    void anularEsIdempotenteYUnaVentaSeAnulaUnaSolaVez() throws Exception {
        long p = producto(dueno(), "Una vez", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "2.00"));
        long id = venta(dueno(), local1(), lv(p, 3)).cuerpo().get("id").asLong();
        Map<String, Object> cuerpo = Map.of("operacionId", op(), "motivo", "Cliente se arrepintió");
        String token = dueno();
        var pool = Executors.newFixedThreadPool(8);
        List<Callable<Respuesta>> tareas = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tareas.add(() -> http.post("/api/v1/ventas/" + id + "/anular", token, cuerpo));
        }
        for (var f : pool.invokeAll(tareas)) {
            assertThat(f.get().estado()).isEqualTo(201);
        }
        pool.shutdown();
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
        assertThat(anular(dueno(), id, "otra vez").estado()).as("con otra operación ya está anulada").isEqualTo(409);
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
        cuadra();
    }

    @Test
    void anularExigeElPermisoYUnMotivoYRespetaElLocal() {
        long p = producto(dueno(), "Permiso", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "2.00"));
        long id = venta(dueno(), local1(), lv(p, 1)).cuerpo().get("id").asLong();
        assertThat(anular(vendedor(local1()), id, "x").estado()).as("el vendedor no anula").isEqualTo(403);
        assertThat(anular(dueno(), id, " ").estado()).isEqualTo(400);
        assertThat(http.post("/api/v1/ventas/" + id + "/anular", dueno(), Map.of("motivo", "x")).estado()).as("sin operacionId").isEqualTo(400);
        String otroLocal = http.usuarioDeCuenta(600, NEGOCIO, false, java.util.Set.of("ANULAR_VENTAS", "VER_TODAS_LAS_VENTAS"), java.util.Set.of(local2()));
        assertThat(anular(otroLocal, id, "x").estado()).as("no es de su local").isEqualTo(404);
        assertThat(anular(dueno(), 9999, "x").estado()).isEqualTo(404);
        assertThat(saldo(p, local1())).isEqualByComparingTo("9");
    }

    @Test
    void unaVentaAnuladaNoAdmiteDevolucionesYUnaConDevolucionesNoSeAnula() {
        long p = producto(dueno(), "Excluyentes", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 20, "2.00"));
        Respuesta a = venta(dueno(), local1(), lv(p, 2));
        Respuesta b = venta(dueno(), local1(), lv(p, 2));
        anular(dueno(), a.cuerpo().get("id").asLong(), "Error");
        assertThat(devolver(dueno(), a.cuerpo().get("id").asLong(), true, null, ld(lineaDe(a, 0), 1)).estado()).isEqualTo(409);
        devolver(dueno(), b.cuerpo().get("id").asLong(), true, null, ld(lineaDe(b, 0), 1));
        assertThat(anular(dueno(), b.cuerpo().get("id").asLong(), "Error").estado()).isEqualTo(409);
        assertThat(saldo(p, local1())).as("20 − 2 + 2 − 2 + 1").isEqualByComparingTo("19");
        cuadra();
    }

    // ---------- Devolución de clientes ----------

    @Test
    void devolverAlStockUsaElCostoDeLaVentaYNoElPromedioDeHoy() {
        long p = producto(dueno(), "Regla 26", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "2.00"));
        Respuesta v = venta(dueno(), local1(), lv(p, 4)); // costo congelado: 4 × 2,00 = 8,00
        entrada(dueno(), local1(), linea(p, 6, "10.00")); // promedio de hoy: (12 + 60) / 12 = 6,00
        assertThat(promedio(p)).isEqualByComparingTo("6.00");

        Respuesta d = devolver(dueno(), v.cuerpo().get("id").asLong(), true, null, ld(lineaDe(v, 0), 1));
        assertThat(d.estado()).isEqualTo(201);
        assertThat(d.cuerpo().get("totalDevuelto").decimalValue()).as("un cuarto de 40,00").isEqualByComparingTo("10.00");
        var mov = d.cuerpo().get("documento").get("movimientos").get(0);
        assertThat(mov.get("tipo").asString()).isEqualTo("DEVOLUCION_CLIENTE");
        assertThat(mov.get("valor").decimalValue()).as("1 × 2,00 congelado").isEqualByComparingTo("2.00");
        assertThat(saldo(p, local1())).as("6 + 6 + 1").isEqualByComparingTo("13");
        assertThat(promedio(p)).isEqualByComparingTo("6.00");
        var venta = http.get("/api/v1/ventas/" + v.cuerpo().get("id").asLong(), dueno()).cuerpo();
        assertThat(venta.get("lineas").get(0).get("devuelta").decimalValue()).isEqualByComparingTo("1");
        assertThat(venta.get("devuelto").decimalValue()).isEqualByComparingTo("10.00");
        cuadra();
    }

    @Test
    void devolverEnVariasVecesCierraExactoSinCentavosSueltos() {
        long p = producto(dueno(), "Tres", "3.33", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        Respuesta v = venta(dueno(), local1(), lv(p, 3));
        long id = v.cuerpo().get("id").asLong();
        BigDecimal total = v.cuerpo().get("total").decimalValue();
        BigDecimal devuelto = BigDecimal.ZERO;
        for (int i = 0; i < 3; i++) {
            devuelto = devuelto.add(devolver(dueno(), id, true, null, ld(lineaDe(v, 0), 1)).cuerpo().get("totalDevuelto").decimalValue());
        }
        assertThat(devuelto).as("devuelto en tres partes = lo vendido").isEqualByComparingTo(total);
        assertThat(devolver(dueno(), id, true, null, ld(lineaDe(v, 0), "0.01")).estado()).as("ya no queda nada").isEqualTo(409);
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
        cuadra();
    }

    @Test
    void noSePuedeDevolverMasDeLoVendido() {
        long p = producto(dueno(), "Tope", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        Respuesta v = venta(dueno(), local1(), lv(p, 3));
        long id = v.cuerpo().get("id").asLong();
        assertThat(devolver(dueno(), id, true, null, ld(lineaDe(v, 0), 4)).estado()).isEqualTo(409);
        assertThat(devolver(dueno(), id, true, null, ld(lineaDe(v, 0), 2)).estado()).isEqualTo(201);
        Respuesta mas = devolver(dueno(), id, true, null, ld(lineaDe(v, 0), 2));
        assertThat(mas.estado()).isEqualTo(409);
        assertThat(mas.cuerpo().get("detail").asString()).contains("solo quedan 1");
        assertThat(devolver(dueno(), id, true, null, ld(999999, 1)).estado()).as("línea de otra venta").isEqualTo(404);
        assertThat(devolver(dueno(), id, true, null, ld(lineaDe(v, 0), 0)).estado()).isEqualTo(400);
        assertThat(saldo(p, local1())).isEqualByComparingTo("9");
    }

    @Test
    void dosDevolucionesSimultaneasDeLoMismoSoloAceptanUna() throws Exception {
        long p = producto(dueno(), "Carrera", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        Respuesta v = venta(dueno(), local1(), lv(p, 2));
        long id = v.cuerpo().get("id").asLong();
        long linea = lineaDe(v, 0);
        String token = dueno();
        var pool = Executors.newFixedThreadPool(8);
        List<Callable<Respuesta>> tareas = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tareas.add(() -> devolver(token, id, true, null, ld(linea, 2)));
        }
        long ok = 0;
        for (var f : pool.invokeAll(tareas)) {
            ok += f.get().estado() == 201 ? 1 : 0;
        }
        pool.shutdown();
        assertThat(ok).isEqualTo(1);
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
        cuadra();
    }

    @Test
    void siNoVuelveAlStockPideMotivoYDejaLaMermaEnElKardex() {
        long p = producto(dueno(), "Dañado", "10.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "3.00"));
        Respuesta v = venta(dueno(), local1(), lv(p, 2));
        long id = v.cuerpo().get("id").asLong();

        assertThat(devolver(dueno(), id, false, null, ld(lineaDe(v, 0), 1)).estado()).as("sin motivo").isEqualTo(400);
        Respuesta d = devolver(dueno(), id, false, "Llegó roto", ld(lineaDe(v, 0), 1));
        assertThat(d.estado()).isEqualTo(201);
        assertThat(saldo(p, local1())).as("no vuelve: sigue en 8").isEqualByComparingTo("8");
        var movs = d.cuerpo().get("documento").get("movimientos");
        assertThat(movs.findValuesAsString("tipo")).containsExactly("DEVOLUCION_CLIENTE", "BAJA");
        assertThat(movs.get(1).get("cantidad").decimalValue()).isEqualByComparingTo("-1");
        assertThat(movs.get(1).get("valor").decimalValue()).as("la pérdida, al costo de la venta").isEqualByComparingTo("3.00");
        assertThat(movs.get(1).get("motivo").asString()).isEqualTo("Llegó roto");
        assertThat(movs.get(1).get("parejaId").asLong()).isEqualTo(movs.get(0).get("id").asLong());
        assertThat(valorAcumulado(p)).as("el valor del inventario no cambia").isEqualByComparingTo("24.00");
        cuadra();
    }

    @Test
    void devolverUnaVentaEnVariosLotesRegresaACadaLoteSuCantidad() {
        Map<String, Object> d = new java.util.HashMap<>(Map.of("nombre", "Con lotes", "precioSinIva", 5, "tarifaIvaId", 2, "controlaLotes", true));
        long p = http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();
        var hoy = java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil"));
        for (int i = 0; i < 2; i++) {
            Map<String, Object> l = linea(p, 3, "1.00");
            l.put("lote", "L" + i);
            l.put("caducidad", hoy.plusDays(10 + i).toString());
            entrada(dueno(), local1(), l);
        }
        Respuesta v = venta(dueno(), local1(), lv(p, 5)); // 3 de L0 y 2 de L1
        long id = v.cuerpo().get("id").asLong();
        devolver(dueno(), id, true, null, ld(lineaDe(v, 0), 4));
        var lotes = jdbc.sql("SELECT l.codigo || ':' || s.cantidad FROM saldo s JOIN lote l ON l.id = s.lote_id ORDER BY l.codigo").query(String.class).list();
        assertThat(lotes).containsExactly("L0:3.00", "L1:2.00");
        devolver(dueno(), id, true, null, ld(lineaDe(v, 0), 1));
        assertThat(saldo(p, local1())).isEqualByComparingTo("6");
        cuadra();
    }

    @Test
    void devolverExigeElPermisoYElLocal() {
        long p = producto(dueno(), "Permisos", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        Respuesta v = venta(dueno(), local1(), lv(p, 2));
        long id = v.cuerpo().get("id").asLong();
        assertThat(devolver(con(NEGOCIO, "VER_STOCK"), id, true, null, ld(lineaDe(v, 0), 1)).estado()).isEqualTo(403);
        String otroLocal = http.usuarioDeCuenta(601, NEGOCIO, false, java.util.Set.of("REGISTRAR_DEVOLUCIONES"), java.util.Set.of(local2()));
        assertThat(devolver(otroLocal, id, true, null, ld(lineaDe(v, 0), 1)).estado()).isEqualTo(404);
        assertThat(devolver(vendedor(local1()), id, true, null, ld(lineaDe(v, 0), 1)).estado()).isEqualTo(201);
    }

    @Test
    void laDevolucionEsIdempotente() {
        long p = producto(dueno(), "Idem", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        Respuesta v = venta(dueno(), local1(), lv(p, 2));
        Map<String, Object> cuerpo = Map.of("operacionId", op(), "ventaId", v.cuerpo().get("id").asLong(), "regresaAlStock", true, "lineas", List.of(ld(lineaDe(v, 0), 1)));
        Respuesta a = http.post("/api/v1/devoluciones/clientes", dueno(), cuerpo);
        Respuesta b = http.post("/api/v1/devoluciones/clientes", dueno(), cuerpo);
        assertThat(b.estado()).isEqualTo(201);
        assertThat(b.cuerpo().get("id").asLong()).isEqualTo(a.cuerpo().get("id").asLong());
        assertThat(saldo(p, local1())).isEqualByComparingTo("9");
    }

    // ---------- Devolución a proveedores ----------

    @Test
    void devolverAlProveedorSacaStockAlPromedioYAnotaAlProveedor() {
        long p = producto(dueno(), "Devuelto", "5.00", 2);
        entrada(dueno(), local1(), linea(p, 10, "3.00"));
        Respuesta r = http.post("/api/v1/devoluciones/proveedores", dueno(), Map.of("operacionId", op(), "localId", local1(), "proveedor", "Distribuidora Andina", "motivo", "Defecto de fábrica",
                "lineas", List.of(lv(p, 4))));
        assertThat(r.estado()).isEqualTo(201);
        assertThat(r.cuerpo().get("tipo").asString()).isEqualTo("PROVEEDOR");
        assertThat(r.cuerpo().get("proveedor").asString()).isEqualTo("Distribuidora Andina");
        var mov = r.cuerpo().get("documento").get("movimientos").get(0);
        assertThat(mov.get("tipo").asString()).isEqualTo("DEVOLUCION_PROVEEDOR");
        assertThat(mov.get("cantidad").decimalValue()).isEqualByComparingTo("-4");
        assertThat(mov.get("valor").decimalValue()).isEqualByComparingTo("12.00");
        assertThat(saldo(p, local1())).isEqualByComparingTo("6");
        assertThat(valorAcumulado(p)).isEqualByComparingTo("18.00");
        assertThat(http.post("/api/v1/devoluciones/proveedores", dueno(), Map.of("operacionId", op(), "localId", local1(), "lineas", List.of(lv(p, 7)))).codigo()).isEqualTo("STOCK_INSUFICIENTE");
        assertThat(http.post("/api/v1/devoluciones/proveedores", con(NEGOCIO, "VER_STOCK"), Map.of("operacionId", op(), "localId", local1(), "lineas", List.of(lv(p, 1)))).estado()).isEqualTo(403);
        cuadra();
    }
}
