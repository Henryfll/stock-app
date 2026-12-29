package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Entradas, costo promedio, bajas, transferencias, lotes y el ajuste de costo: las reglas de dinero del kárdex. */
@SuppressWarnings("unchecked")
class InventarioIT extends BaseCatalogoIT {

    @Test
    void laEntradaSumaStockYElCostoPromedioEsPonderado() {
        long p = producto(dueno(), "Arroz", "1.00", 1);
        Respuesta r = entrada(dueno(), local1(), linea(p, 10, "2.00"));
        assertThat(r.estado()).isEqualTo(201);
        assertThat(r.cuerpo().get("movimientos").get(0).get("valor").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
        assertThat(promedio(p)).isEqualByComparingTo("2.00");

        entrada(dueno(), local1(), linea(p, 10, "3.00"));
        assertThat(promedio(p)).as("10 a 2 y 10 a 3 → 2,50").isEqualByComparingTo("2.50");
        assertThat(valorAcumulado(p)).isEqualByComparingTo("50.00");
        assertThat(saldo(p, local1())).isEqualByComparingTo("20");
        cuadra();
    }

    @Test
    void laEntradaPorPresentacionSeConvierteALaUnidadBase() {
        long p = producto(dueno(), "Gaseosa", "1.00", 1);
        long caja = http.post("/api/v1/productos/" + p + "/presentaciones", dueno(), Map.of("nombre", "Caja x12", "equivalencia", 12)).cuerpo().get("presentaciones").get(0).get("id").asLong();
        Map<String, Object> l = linea(p, 2, "9.60");
        l.put("presentacionId", caja);
        Respuesta r = entrada(dueno(), local1(), l);

        assertThat(saldo(p, local1())).as("2 cajas de 12").isEqualByComparingTo("24");
        assertThat(r.cuerpo().get("movimientos").get(0).get("valor").decimalValue()).as("2 × 9,60").isEqualByComparingTo("19.20");
        assertThat(promedio(p)).as("19,20 / 24").isEqualByComparingTo("0.80");
    }

    @Test
    void unaEntradaSinCostoNoCambiaElPromedioYQuedaPendiente() {
        long p = producto(dueno(), "Harina", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "2.00"));
        Respuesta sin = entrada(dueno(), local1(), linea(p, 10));

        var mov = sin.cuerpo().get("movimientos").get(0);
        assertThat(mov.get("valor").decimalValue()).as("valorada al promedio vigente").isEqualByComparingTo("20.00");
        assertThat(mov.get("sinCosto").asBoolean()).isTrue();
        assertThat(promedio(p)).isEqualByComparingTo("2.00");
        assertThat(saldo(p, local1())).isEqualByComparingTo("20");
        assertThat(valorAcumulado(p)).isEqualByComparingTo("40.00");
        cuadra();
    }

    @Test
    void sinCostoPrevioLasUnidadesNoTienenValorYElPrimerCostoValoraTodoElStock() {
        long p = producto(dueno(), "Sal", "1.00", 1);
        Respuesta sin = entrada(dueno(), local1(), linea(p, 10));
        assertThat(sin.cuerpo().get("movimientos").get(0).has("valor")).as("sin promedio no hay valor").isFalse();
        assertThat(promedio(p)).isNull();

        entrada(dueno(), local1(), linea(p, 10, "5.00"));
        assertThat(promedio(p)).isEqualByComparingTo("5.00");
        assertThat(valorAcumulado(p)).as("20 unidades × 5").isEqualByComparingTo("100.00");
    }

    @Test
    void completarElCostoSigueElEjemploDeLaEspecificacion() {
        long p = producto(dueno(), "Azúcar", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "2.00"));
        long pendiente = entrada(dueno(), local1(), linea(p, 10)).cuerpo().get("movimientos").get(0).get("id").asLong();
        baja(dueno(), local1(), "Prueba", linea(p, 5));
        assertThat(valorAcumulado(p)).isEqualByComparingTo("30.00");

        Map<String, Object> peticion = Map.of("operacionId", op(), "movimientoId", pendiente, "costoUnitario", new BigDecimal("3.00"));
        Respuesta r = http.post("/api/v1/costos/completar", dueno(), peticion);
        assertThat(r.estado()).isEqualTo(201);
        assertThat(r.cuerpo().get("movimientos").get(0).get("tipo").asString()).isEqualTo("AJUSTE_COSTO");
        assertThat(r.cuerpo().get("movimientos").get(0).get("cantidad").decimalValue()).isEqualByComparingTo("0");
        assertThat(valorAcumulado(p)).as("30 + 10 × (3 − 2)").isEqualByComparingTo("40.00");
        assertThat(promedio(p)).as("40 / 15").isEqualByComparingTo("2.67");

        assertThat(http.post("/api/v1/costos/completar", dueno(), peticion).cuerpo().get("id").asLong()).as("mismo operacionId: el original").isEqualTo(r.cuerpo().get("id").asLong());
        assertThat(valorAcumulado(p)).isEqualByComparingTo("40.00");
        Respuesta otra = http.post("/api/v1/costos/completar", dueno(), Map.of("operacionId", op(), "movimientoId", pendiente, "costoUnitario", 4));
        assertThat(otra.estado()).as("una entrada se completa una sola vez").isEqualTo(409);
        assertThat(jdbc.sql("SELECT valor FROM movimiento_kardex WHERE id = :id").param("id", pendiente).query(BigDecimal.class).single()).as("el movimiento original no se toca").isEqualByComparingTo("20.00");
        cuadra();
    }

    @Test
    void completarElCostoDeUnProductoQueNuncaLoTuvoLoVuelvePromedio() {
        long p = producto(dueno(), "Aceite", "1.00", 1);
        long pendiente = entrada(dueno(), local1(), linea(p, 8)).cuerpo().get("movimientos").get(0).get("id").asLong();
        http.post("/api/v1/costos/completar", dueno(), Map.of("operacionId", op(), "movimientoId", pendiente, "costoUnitario", new BigDecimal("1.25")));
        assertThat(promedio(p)).isEqualByComparingTo("1.25");
        assertThat(valorAcumulado(p)).isEqualByComparingTo("10.00");
    }

    @Test
    void soloQuienVeCostosLosEscribeLosLeeYLosCompleta() {
        long p = producto(dueno(), "Fideos", "1.00", 1);
        String bodeguero = http.usuario(NEGOCIO, false, java.util.Set.of("REGISTRAR_ENTRADAS", "VER_STOCK", "DAR_DE_BAJA"), java.util.Set.of(local1()));
        assertThat(entrada(bodeguero, local1(), linea(p, 5, "1.00")).estado()).as("no puede digitar costo").isEqualTo(403);
        Respuesta sin = entrada(bodeguero, local1(), linea(p, 5));
        assertThat(sin.estado()).isEqualTo(201);
        assertThat(sin.cuerpo().get("movimientos").get(0).has("valor")).isFalse();
        long pendiente = sin.cuerpo().get("movimientos").get(0).get("id").asLong();
        assertThat(http.post("/api/v1/costos/completar", bodeguero, Map.of("operacionId", op(), "movimientoId", pendiente, "costoUnitario", 1)).estado()).isEqualTo(403);
        var kardex = http.get("/api/v1/kardex?productoId=" + p, bodeguero).cuerpo().get("items").get(0);
        assertThat(kardex.has("valor")).as("sin permiso no hay valores en el kárdex").isFalse();
        assertThat(http.get("/api/v1/stock/productos/" + p, bodeguero).cuerpo().has("costoPromedio")).isFalse();
        assertThat(http.get("/api/v1/stock/productos/" + p, dueno()).cuerpo().has("costoPromedio")).isFalse(); // aún sin costo
        assertThat(http.get("/api/v1/kardex?sinCosto=true", bodeguero).cuerpo().get("items")).hasSize(1);
        http.post("/api/v1/costos/completar", dueno(), Map.of("operacionId", op(), "movimientoId", pendiente, "costoUnitario", 2));
        assertThat(http.get("/api/v1/kardex?sinCosto=true", dueno()).cuerpo().get("items")).as("completada deja de aparecer").isEmpty();
    }

    @Test
    void elMismoOperacionIdDevuelveElDocumentoOriginalSinRepetirEfectos() {
        long p = producto(dueno(), "Leche", "1.00", 1);
        Map<String, Object> cuerpo = Map.of("operacionId", op(), "localId", local1(), "lineas", List.of(linea(p, 10, "1.00")));
        Respuesta a = http.post("/api/v1/entradas", dueno(), cuerpo);
        Respuesta b = http.post("/api/v1/entradas", dueno(), cuerpo);
        assertThat(a.estado()).isEqualTo(201);
        assertThat(b.estado()).as("el mismo código HTTP").isEqualTo(201);
        assertThat(b.cuerpo().get("id").asLong()).isEqualTo(a.cuerpo().get("id").asLong());
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
        assertThat(jdbc.sql("SELECT count(*) FROM movimiento_kardex").query(Long.class).single()).isEqualTo(1);

        Respuesta otroTipo = http.post("/api/v1/bajas", dueno(), Map.of("operacionId", cuerpo.get("operacionId"), "localId", local1(), "motivo", "x", "lineas", List.of(linea(p, 1))));
        assertThat(otroTipo.estado()).isEqualTo(409);
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
    }

    @Test
    void cienReintentosSimultaneosDeLaMismaOperacionCreanUnSoloDocumento() throws Exception {
        long p = producto(dueno(), "Café", "1.00", 1);
        Map<String, Object> cuerpo = Map.of("operacionId", op(), "localId", local1(), "lineas", List.of(linea(p, 3, "2.00")));
        String token = dueno();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(20);
        List<java.util.concurrent.Future<Respuesta>> futuros = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            futuros.add(pool.submit(() -> http.post("/api/v1/entradas", token, cuerpo)));
        }
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (var f : futuros) {
            Respuesta r = f.get();
            assertThat(r.estado()).isEqualTo(201);
            ids.add(r.cuerpo().get("id").asLong());
        }
        pool.shutdown();
        assertThat(ids).hasSize(1);
        assertThat(saldo(p, local1())).isEqualByComparingTo("3");
        assertThat(jdbc.sql("SELECT count(*) FROM documento").query(Long.class).single()).isEqualTo(1);
        cuadra();
    }

    @Test
    void laBajaPideMotivoYNuncaDejaStockNegativoNiUnaSalidaParcial() {
        long a = producto(dueno(), "Producto A", "1.00", 1);
        long b = producto(dueno(), "Producto B", "1.00", 1);
        entrada(dueno(), local1(), linea(a, 10, "1.00"), linea(b, 2, "1.00"));

        assertThat(baja(dueno(), local1(), " ", linea(a, 1)).estado()).as("sin motivo").isEqualTo(400);
        Respuesta fallida = baja(dueno(), local1(), "Daño", linea(a, 5), linea(b, 3));
        assertThat(fallida.estado()).isEqualTo(409);
        assertThat(fallida.codigo()).isEqualTo("STOCK_INSUFICIENTE");
        assertThat(saldo(a, local1())).as("la línea que sí alcanzaba tampoco se aplicó").isEqualByComparingTo("10");
        assertThat(saldo(b, local1())).isEqualByComparingTo("2");
        assertThat(jdbc.sql("SELECT count(*) FROM documento WHERE tipo = 'BAJA'").query(Long.class).single()).isZero();

        Respuesta ok = baja(dueno(), local1(), "Consumo propio", linea(a, 4));
        assertThat(ok.cuerpo().get("movimientos").get(0).get("cantidad").decimalValue()).isEqualByComparingTo("-4");
        assertThat(ok.cuerpo().get("movimientos").get(0).get("valor").decimalValue()).isEqualByComparingTo("4.00");
        assertThat(ok.cuerpo().get("motivo").asString()).isEqualTo("Consumo propio");
        assertThat(saldo(a, local1())).isEqualByComparingTo("6");
        assertThat(valorAcumulado(a)).isEqualByComparingTo("6.00");
        cuadra();
    }

    @Test
    void alLlegarElStockACeroElValorAcumuladoSeReiniciaSinResiduos() {
        long p = producto(dueno(), "Tornillo", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 3, "0.33"));
        entrada(dueno(), local1(), linea(p, 3, "0.34"));
        baja(dueno(), local1(), "Todo", linea(p, 6));
        assertThat(saldo(p, local1())).isZero();
        assertThat(valorAcumulado(p)).isEqualByComparingTo("0");
        assertThat(promedio(p)).as("conserva el último promedio conocido").isNotNull();
        cuadra();
    }

    @Test
    void sinLotesCadaProductoUsaSuLoteImplicito() {
        long p = producto(dueno(), "Clavos", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 4, "1.00"));
        entrada(dueno(), local1(), linea(p, 6, "1.00"));
        assertThat(jdbc.sql("SELECT count(*) FROM lote WHERE producto_id = :p").param("p", p).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT implicito FROM lote WHERE producto_id = :p").param("p", p).query(Boolean.class).single()).isTrue();
        var stock = http.get("/api/v1/stock/productos/" + p, dueno()).cuerpo();
        assertThat(stock.get("cantidadTotal").decimalValue()).isEqualByComparingTo("10");
        assertThat(stock.get("saldos").get(0).has("lote")).as("el lote implícito no se muestra").isFalse();
    }

    // ---------- Lotes y caducidad ----------

    private long conLotes(String nombre) {
        Map<String, Object> d = new HashMap<>(Map.of("nombre", nombre, "precioSinIva", 1, "tarifaIvaId", 1, "controlaLotes", true));
        return http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();
    }

    private static Map<String, Object> lote(Map<String, Object> linea, String codigo, LocalDate caducidad) {
        linea.put("lote", codigo);
        if (caducidad != null) {
            linea.put("caducidad", caducidad.toString());
        }
        return linea;
    }

    @Test
    void laBajaTomaPrimeroElLoteQueVenceAntesYLosSinFechaVanAlFinal() {
        long p = conLotes("Yogur");
        LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Guayaquil"));
        entrada(dueno(), local1(), lote(linea(p, 5, "1.00"), "SIN-FECHA", null));
        entrada(dueno(), local1(), lote(linea(p, 5, "1.00"), "LEJANO", hoy.plusDays(90)));
        entrada(dueno(), local1(), lote(linea(p, 5, "1.00"), "CERCANO", hoy.plusDays(10)));

        Respuesta r = baja(dueno(), local1(), "Prueba", linea(p, 7));
        List<String> lotes = jdbc.sql("SELECT l.codigo || ':' || (-m.cantidad) FROM movimiento_kardex m JOIN lote l ON l.id = m.lote_id WHERE m.tipo = 'BAJA' ORDER BY m.id")
                .query(String.class).list();
        assertThat(lotes).containsExactly("CERCANO:5.00", "LEJANO:2.00");
        assertThat(r.cuerpo().get("movimientos")).hasSize(2);
        cuadra();
    }

    @Test
    void elUsuarioPuedeElegirElLote() {
        long p = conLotes("Queso");
        LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Guayaquil"));
        entrada(dueno(), local1(), lote(linea(p, 5, "1.00"), "A", hoy.plusDays(5)));
        entrada(dueno(), local1(), lote(linea(p, 5, "1.00"), "B", hoy.plusDays(50)));
        long b = jdbc.sql("SELECT id FROM lote WHERE codigo = 'B'").query(Long.class).single();
        Map<String, Object> l = linea(p, 3);
        l.put("loteId", b);
        baja(dueno(), local1(), "Elegido", l);
        assertThat(jdbc.sql("SELECT cantidad FROM saldo WHERE lote_id = :l").param("l", b).query(BigDecimal.class).single()).isEqualByComparingTo("2");
        Map<String, Object> demasiado = linea(p, 3);
        demasiado.put("loteId", b);
        assertThat(baja(dueno(), local1(), "Elegido", demasiado).estado()).as("ese lote ya no alcanza aunque el otro sí").isEqualTo(409);
    }

    @Test
    void unLoteVencidoNoSeTransfiereSoloSeDaDeBaja() {
        long p = conLotes("Crema");
        LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Guayaquil"));
        entrada(dueno(), local1(), lote(linea(p, 5, "1.00"), "VENCIDO", hoy.minusDays(1)));
        long otro = local2();

        Respuesta t = transferir(dueno(), local1(), otro, linea(p, 1));
        assertThat(t.estado()).isEqualTo(409);
        assertThat(t.codigo()).isEqualTo("STOCK_INSUFICIENTE");
        assertThat(baja(dueno(), local1(), "Caducó", linea(p, 5)).estado()).isEqualTo(201);
        assertThat(saldo(p, local1())).isZero();
        cuadra();
    }

    @Test
    void sinLoteDigitadoLaEntradaCreaUnoAutomaticoPorDia() {
        long p = conLotes("Jabón líquido");
        entrada(dueno(), local1(), linea(p, 2, "1.00"));
        entrada(dueno(), local1(), linea(p, 3, "1.00"));
        assertThat(jdbc.sql("SELECT count(*) FROM lote WHERE producto_id = :p").param("p", p).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT codigo FROM lote WHERE producto_id = :p").param("p", p).query(String.class).single()).startsWith("AUTO-");
        LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Guayaquil"));
        entrada(dueno(), local1(), lote(linea(p, 1, "1.00"), "L1", hoy.plusDays(30)));
        assertThat(entrada(dueno(), local1(), lote(linea(p, 1, "1.00"), "L1", hoy.plusDays(31))).estado()).as("un lote no cambia de caducidad").isEqualTo(409);
    }

    @Test
    void laListaDeVencimientosSeparaLoVencidoDeLoProximoYRespetaElPlazo() {
        long p = conLotes("Medicina");
        LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Guayaquil"));
        entrada(dueno(), local1(), lote(linea(p, 1, "1.00"), "VENCIDO", hoy.minusDays(3)));
        entrada(dueno(), local1(), lote(linea(p, 1, "1.00"), "PRONTO", hoy.plusDays(20)));
        entrada(dueno(), local1(), lote(linea(p, 1, "1.00"), "LEJOS", hoy.plusDays(200)));
        entrada(dueno(), local1(), lote(linea(p, 1, "1.00"), "SIN-FECHA", null));

        var lista = http.get("/api/v1/lotes/vencimientos", dueno()).cuerpo();
        assertThat(lista.findValuesAsString("lote")).containsExactly("VENCIDO", "PRONTO");
        assertThat(lista.get(0).get("vencido").asBoolean()).isTrue();
        assertThat(lista.get(1).get("diasRestantes").asLong()).isEqualTo(20);
        assertThat(http.get("/api/v1/lotes/vencimientos?dias=10", dueno()).cuerpo().findValuesAsString("lote")).containsExactly("VENCIDO");
        assertThat(http.put("/api/v1/configuracion/aviso-caducidad", dueno(), Map.of("dias", 300)).estado()).isEqualTo(200);
        assertThat(http.get("/api/v1/lotes/vencimientos", dueno()).cuerpo().findValuesAsString("lote")).containsExactly("VENCIDO", "PRONTO", "LEJOS");
        assertThat(http.put("/api/v1/configuracion/aviso-caducidad", dueno(), Map.of("dias", 0)).estado()).isEqualTo(400);
    }

    // ---------- Transferencias ----------

    @Test
    void laTransferenciaMueveStockConservaElLoteYNoCambiaElCosto() {
        long p = conLotes("Detergente");
        LocalDate cad = LocalDate.now(java.time.ZoneId.of("America/Guayaquil")).plusDays(40);
        entrada(dueno(), local1(), lote(linea(p, 10, "2.00"), "L7", cad));
        long otro = local2();
        BigDecimal antes = valorAcumulado(p);

        Respuesta r = transferir(dueno(), local1(), otro, linea(p, 4));
        assertThat(r.estado()).isEqualTo(201);
        var movs = r.cuerpo().get("movimientos");
        assertThat(movs).hasSize(2);
        assertThat(movs.get(0).get("tipo").asString()).isEqualTo("TRANSFERENCIA_SALIDA");
        assertThat(movs.get(1).get("tipo").asString()).isEqualTo("TRANSFERENCIA_ENTRADA");
        assertThat(movs.get(1).get("parejaId").asLong()).isEqualTo(movs.get(0).get("id").asLong());
        assertThat(movs.get(0).get("valor").decimalValue()).isEqualByComparingTo(movs.get(1).get("valor").decimalValue());
        assertThat(saldo(p, local1())).isEqualByComparingTo("6");
        assertThat(saldo(p, otro)).isEqualByComparingTo("4");
        assertThat(jdbc.sql("SELECT l.codigo || ':' || l.caducidad FROM saldo s JOIN lote l ON l.id = s.lote_id WHERE s.local_id = :l").param("l", otro).query(String.class).single())
                .isEqualTo("L7:" + cad);
        assertThat(valorAcumulado(p)).as("el costo del negocio no cambia").isEqualByComparingTo(antes);
        assertThat(promedio(p)).isEqualByComparingTo("2.00");
        cuadra();
    }

    @Test
    void laTransferenciaValidaLocalesAlcanceYStock() {
        long p = producto(dueno(), "Cable", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 3, "1.00"));
        long otro = local2();

        assertThat(transferir(dueno(), local1(), local1(), linea(p, 1)).estado()).isEqualTo(400);
        assertThat(transferir(dueno(), local1(), 9999, linea(p, 1)).estado()).isEqualTo(404);
        assertThat(transferir(dueno(), local1(), otro, linea(p, 4)).estado()).isEqualTo(409);
        assertThat(saldo(p, otro)).isZero();

        String empleado = http.usuario(NEGOCIO, false, java.util.Set.of("TRANSFERIR", "VER_STOCK"), java.util.Set.of(otro));
        assertThat(transferir(empleado, local1(), otro, linea(p, 1)).estado()).as("no tiene asignado el local de origen").isEqualTo(403);
        assertThat(transferir(http.usuario(NEGOCIO, false, java.util.Set.of("VER_STOCK"), java.util.Set.of(local1())), local1(), otro, linea(p, 1)).estado()).as("sin el permiso").isEqualTo(403);
    }

    @Test
    void unEmpleadoSoloOperaYConsultaEnSusLocales() {
        long p = producto(dueno(), "Lámpara", "1.00", 1);
        long otro = local2();
        entrada(dueno(), otro, linea(p, 5, "1.00"));
        String empleado = http.usuario(NEGOCIO, false, java.util.Set.of("REGISTRAR_ENTRADAS", "VER_STOCK", "DAR_DE_BAJA"), java.util.Set.of(local1()));

        assertThat(entrada(empleado, otro, linea(p, 1)).estado()).isEqualTo(403);
        assertThat(baja(empleado, otro, "x", linea(p, 1)).estado()).isEqualTo(403);
        assertThat(http.get("/api/v1/kardex?productoId=" + p + "&localId=" + otro, empleado).estado()).isEqualTo(403);
        assertThat(http.get("/api/v1/kardex?productoId=" + p, empleado).cuerpo().get("items")).as("no ve movimientos de locales ajenos").isEmpty();
        assertThat(http.get("/api/v1/stock?localId=" + otro, empleado).estado()).isEqualTo(403);
        assertThat(http.get("/api/v1/stock/productos/" + p, empleado).cuerpo().get("saldos")).isEmpty();
        assertThat(entrada(empleado, local1(), linea(p, 1)).estado()).isEqualTo(201);
    }

    // ---------- Kárdex ----------

    @Test
    void elKardexMuestraElSaldoTrasCadaMovimientoYPagina() {
        long p = producto(dueno(), "Pila", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        baja(dueno(), local1(), "Daño", linea(p, 3));
        entrada(dueno(), local1(), linea(p, 5, "1.00"));

        var items = http.get("/api/v1/kardex?productoId=" + p, dueno()).cuerpo().get("items");
        assertThat(items.findValuesAsString("tipo")).containsExactly("ENTRADA", "BAJA", "ENTRADA");
        assertThat(items.get(0).get("saldo").decimalValue()).isEqualByComparingTo("12");
        assertThat(items.get(1).get("saldo").decimalValue()).isEqualByComparingTo("7");
        assertThat(items.get(2).get("saldo").decimalValue()).isEqualByComparingTo("10");

        var primera = http.get("/api/v1/kardex?productoId=" + p + "&limite=2", dueno()).cuerpo();
        assertThat(primera.get("items")).hasSize(2);
        long siguiente = primera.get("siguiente").asLong();
        var segunda = http.get("/api/v1/kardex?productoId=" + p + "&limite=2&cursor=" + siguiente, dueno()).cuerpo();
        assertThat(segunda.get("items")).hasSize(1);
        assertThat(segunda.get("items").get(0).get("saldo").decimalValue()).as("el saldo no depende de la página").isEqualByComparingTo("10");
        assertThat(segunda.has("siguiente")).isFalse();
        assertThat(http.get("/api/v1/kardex", dueno()).estado()).as("hay que elegir producto").isEqualTo(400);
    }

    @Test
    void elKardexFiltraPorLocalYElSaldoEsDeEseLocal() {
        long p = producto(dueno(), "Foco", "1.00", 1);
        long otro = local2();
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        transferir(dueno(), local1(), otro, linea(p, 4));
        var enOtro = http.get("/api/v1/kardex?productoId=" + p + "&localId=" + otro, dueno()).cuerpo().get("items");
        assertThat(enOtro).hasSize(1);
        assertThat(enOtro.get(0).get("saldo").decimalValue()).isEqualByComparingTo("4");
        var total = http.get("/api/v1/kardex?productoId=" + p, dueno()).cuerpo().get("items");
        assertThat(total).hasSize(3);
        assertThat(total.get(0).get("saldo").decimalValue()).as("el total del negocio no cambia con la transferencia").isEqualByComparingTo("10");
    }

    // ---------- Stock mínimo ----------

    @Test
    void elStockMinimoPorLocalListaLoQueHayQueReponer() {
        long a = producto(dueno(), "Producto A", "1.00", 1);
        long b = producto(dueno(), "Producto B", "1.00", 1);
        long c = producto(dueno(), "Producto C", "1.00", 1);
        entrada(dueno(), local1(), linea(a, 3, "1.00"), linea(b, 20, "1.00"), linea(c, 1, "1.00"));
        http.put("/api/v1/stock-minimo", dueno(), Map.of("productoId", a, "localId", local1(), "minimo", 3));
        http.put("/api/v1/stock-minimo", dueno(), Map.of("productoId", b, "localId", local1(), "minimo", 5));

        var reponer = http.get("/api/v1/stock?localId=" + local1() + "&soloReponer=true", dueno()).cuerpo();
        assertThat(reponer.get("items").findValuesAsString("nombre")).containsExactly("Producto A");
        assertThat(reponer.get("items").get(0).get("bajoMinimo").asBoolean()).isTrue();
        var todos = http.get("/api/v1/stock?localId=" + local1(), dueno()).cuerpo();
        assertThat(todos.get("total").asLong()).isEqualTo(3);
        assertThat(http.put("/api/v1/stock-minimo", con(NEGOCIO, "VER_STOCK"), Map.of("productoId", a, "localId", local1(), "minimo", 1)).estado()).isEqualTo(403);
        http.put("/api/v1/stock-minimo", dueno(), Map.of("productoId", a, "localId", local1()));
        assertThat(http.get("/api/v1/stock?localId=" + local1() + "&soloReponer=true", dueno()).cuerpo().get("items")).isEmpty();
    }

    // ---------- Reglas que dependen del stock ----------

    @Test
    void conStockNoSeEliminaElProductoNiSeDesactivaElLocalHastaDejarloEnCero() {
        long p = producto(dueno(), "Mesa", "1.00", 1);
        long otro = local2();
        entrada(dueno(), otro, linea(p, 2, "1.00"));

        assertThat(http.delete("/api/v1/productos/" + p, dueno()).estado()).isEqualTo(409);
        assertThat(http.post("/api/v1/locales/" + otro + "/desactivar", dueno(), null).estado()).isEqualTo(409);
        baja(dueno(), otro, "Retiro", linea(p, 2));
        assertThat(http.post("/api/v1/locales/" + otro + "/desactivar", dueno(), null).estado()).isEqualTo(200);
        assertThat(entrada(dueno(), otro, linea(p, 1, "1.00")).estado()).as("un local desactivado no recibe stock").isEqualTo(400);
        assertThat(http.delete("/api/v1/productos/" + p, dueno()).estado()).isEqualTo(204);
        assertThat(jdbc.sql("SELECT count(*) FROM movimiento_kardex WHERE producto_id = :p").param("p", p).query(Long.class).single()).as("el historial se conserva").isEqualTo(2);
    }

    @Test
    void ningunNegocioVeNiMueveElStockDeOtro() {
        long p = producto(dueno(), "Privado", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        long localAjeno = jdbc.sql("SELECT min(id) FROM local WHERE negocio_id = 2").query(Long.class).single();
        String ajeno = dueno(OTRO);

        assertThat(entrada(ajeno, localAjeno, linea(p, 1, "1.00")).estado()).as("producto de otro negocio").isEqualTo(404);
        assertThat(entrada(ajeno, local1(), linea(producto(ajeno, "Suyo", "1.00", 1), 1)).estado()).as("local de otro negocio").isEqualTo(404);
        assertThat(baja(ajeno, localAjeno, "x", linea(p, 1)).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/stock/productos/" + p, ajeno).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/kardex?productoId=" + p, ajeno).cuerpo().get("items")).isEmpty();
        assertThat(http.get("/api/v1/stock?localId=" + local1(), ajeno).cuerpo().get("total").asLong()).as("el local no es suyo: no hay existencias que ver").isEqualTo(1);
        assertThat(saldo(p, local1())).isEqualByComparingTo("5");
        // El mismo operacionId en otro negocio es otra operación.
        String mismaOp = op();
        long suyo = producto(ajeno, "Otro", "1.00", 1);
        assertThat(http.post("/api/v1/entradas", dueno(), Map.of("operacionId", mismaOp, "localId", local1(), "lineas", List.of(linea(p, 1, "1.00")))).estado()).isEqualTo(201);
        assertThat(http.post("/api/v1/entradas", ajeno, Map.of("operacionId", mismaOp, "localId", localAjeno, "lineas", List.of(linea(suyo, 1, "1.00")))).estado()).isEqualTo(201);
    }

    @Test
    void losPermisosDeCadaOperacionSeExigen() {
        long p = producto(dueno(), "Cosa", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        String soloVer = con(NEGOCIO, "VER_STOCK");
        assertThat(entrada(soloVer, local1(), linea(p, 1)).estado()).isEqualTo(403);
        assertThat(baja(soloVer, local1(), "x", linea(p, 1)).estado()).isEqualTo(403);
        assertThat(transferir(soloVer, local1(), local2(), linea(p, 1)).estado()).isEqualTo(403);
        assertThat(http.get("/api/v1/kardex?productoId=" + p, con(NEGOCIO, "REGISTRAR_ENTRADAS")).estado()).isEqualTo(403);
        assertThat(http.post("/api/v1/conteos", soloVer, Map.of("localId", local1())).estado()).isEqualTo(403);
        assertThat(http.get("/api/v1/kardex?productoId=" + p, null).estado()).isEqualTo(401);
    }

    @Test
    void losDatosDeUnDocumentoSeValidan() {
        long p = producto(dueno(), "Dato", "1.00", 1);
        assertThat(http.post("/api/v1/entradas", dueno(), Map.of("localId", local1(), "lineas", List.of(linea(p, 1)))).estado()).as("sin operacionId").isEqualTo(400);
        assertThat(entrada(dueno(), local1()).estado()).as("sin líneas").isEqualTo(400);
        assertThat(entrada(dueno(), local1(), linea(p, 0)).estado()).isEqualTo(400);
        assertThat(entrada(dueno(), local1(), linea(p, -1)).estado()).isEqualTo(400);
        assertThat(entrada(dueno(), local1(), linea(p, "1.234")).estado()).isEqualTo(400);
        assertThat(entrada(dueno(), local1(), linea(p, 1, -1)).estado()).isEqualTo(400);
        assertThat(entrada(dueno(), local1(), linea(9999, 1)).estado()).isEqualTo(404);
        Map<String, Object> sinLocal = new HashMap<>();
        sinLocal.put("operacionId", op());
        sinLocal.put("lineas", List.of(linea(p, 1)));
        assertThat(http.post("/api/v1/entradas", dueno(), sinLocal).estado()).isEqualTo(400);
        Map<String, Object> mala = linea(p, 1);
        mala.put("presentacionId", 12345);
        assertThat(entrada(dueno(), local1(), mala).estado()).isEqualTo(400);
        assertThat(jdbc.sql("SELECT count(*) FROM documento").query(Long.class).single()).isZero();
    }

    // ---------- Inalterabilidad ----------

    @Test
    void ningunDocumentoNiMovimientoSeModificaNiSeBorra() {
        long p = producto(dueno(), "Fijo", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        for (String sql : List.of("UPDATE movimiento_kardex SET cantidad = 99", "DELETE FROM movimiento_kardex", "TRUNCATE movimiento_kardex",
                "UPDATE documento SET motivo = 'x'", "DELETE FROM documento", "UPDATE documento_linea SET cantidad_base = 1", "DELETE FROM documento_linea")) {
            assertThat(rechaza(sql)).as(sql).isTrue();
        }
        assertThat(jdbc.sql("SELECT cantidad FROM movimiento_kardex").query(BigDecimal.class).single()).isEqualByComparingTo("5");
    }

    private boolean rechaza(String sql) {
        try {
            jdbc.sql(sql).update();
            return false;
        } catch (org.springframework.dao.DataAccessException e) {
            return true;
        }
    }

    @Test
    void laBaseNoPermiteUnSaldoNegativo() {
        long p = producto(dueno(), "Límite", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 1, "1.00"));
        assertThat(rechaza("UPDATE saldo SET cantidad = -1")).isTrue();
    }

    // ---------- Revisión nocturna ----------

    @Test
    void laRevisionNocturnaDetectaUnSaldoQueNoCoincideConElKardex() {
        long p = producto(dueno(), "Revisado", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 5, "1.00"));
        assertThat(revision.revisar()).isEmpty();

        jdbc.sql("UPDATE saldo SET cantidad = cantidad + 1").update(); // un defecto simulado
        var diferencias = revision.revisar();
        assertThat(diferencias).extracting(d -> d.get("clase")).contains("SALDO_VS_KARDEX", "COSTO_VS_SALDOS");
        assertThat(jdbc.sql("SELECT diferencias FROM revision_saldos ORDER BY id DESC LIMIT 1").query(Integer.class).single()).isEqualTo(2);
        assertThat(rechaza("UPDATE revision_saldos SET diferencias = 0")).as("el registro de revisiones es inalterable").isTrue();
        assertThat(saldo(p, local1())).as("no corrige nada sola").isEqualByComparingTo("6");
    }
}
