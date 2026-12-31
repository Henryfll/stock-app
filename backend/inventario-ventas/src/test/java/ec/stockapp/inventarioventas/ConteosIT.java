package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Conteos físicos: se comparan con el kárdex a la hora de corte y se ajustan al aprobar. */
class ConteosIT extends BaseCatalogoIT {

    private long conteo(String token, long local) {
        Respuesta r = http.post("/api/v1/conteos", token, Map.of("localId", local));
        assertThat(r.estado()).isEqualTo(201);
        return r.cuerpo().get("id").asLong();
    }

    private Respuesta contar(String token, long conteo, long producto, Object cantidad) {
        return http.put("/api/v1/conteos/" + conteo + "/lineas", token, Map.of("productoId", producto, "cantidad", new BigDecimal(cantidad.toString())));
    }

    private Respuesta aprobar(String token, long conteo, String op) {
        return http.post("/api/v1/conteos/" + conteo + "/aprobar", token, Map.of("operacionId", op));
    }

    @Test
    void lasVentasPosterioresAlCorteNoCreanDiferenciasFalsas() {
        long p = producto(dueno(), "Arroz", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        long c = conteo(dueno(), local1());
        baja(dueno(), local1(), "Se vendió durante el conteo", linea(p, 2)); // después del corte

        var detalle = contar(dueno(), c, p, 10).cuerpo().get("lineas").get(0);
        assertThat(detalle.get("esperado").decimalValue()).as("lo que el kárdex decía al corte").isEqualByComparingTo("10");
        assertThat(detalle.get("diferencia").decimalValue()).isEqualByComparingTo("0");

        Respuesta r = aprobar(dueno(), c, op());
        assertThat(r.estado()).isEqualTo(201);
        assertThat(r.cuerpo().get("movimientos")).as("sin diferencia no hay ajuste").isEmpty();
        assertThat(saldo(p, local1())).as("no se deshace lo vendido después").isEqualByComparingTo("8");
        assertThat(http.get("/api/v1/conteos/" + c, dueno()).cuerpo().get("estado").asString()).isEqualTo("APROBADO");
        cuadra();
    }

    @Test
    void elSobranteSumaYElFaltanteRestaConElValorAlPromedioVigente() {
        long a = producto(dueno(), "Sobra", "1.00", 1);
        long b = producto(dueno(), "Falta", "1.00", 1);
        entrada(dueno(), local1(), linea(a, 10, "2.00"), linea(b, 10, "3.00"));
        long c = conteo(dueno(), local1());
        contar(dueno(), c, a, 12);
        contar(dueno(), c, b, 7);

        Respuesta r = aprobar(dueno(), c, op());
        var movs = r.cuerpo().get("movimientos");
        assertThat(movs).hasSize(2);
        assertThat(movs.get(0).get("tipo").asString()).isEqualTo("AJUSTE_CONTEO");
        assertThat(movs.get(0).get("cantidad").decimalValue()).isEqualByComparingTo("2");
        assertThat(movs.get(0).get("valor").decimalValue()).isEqualByComparingTo("4.00");
        assertThat(movs.get(1).get("cantidad").decimalValue()).isEqualByComparingTo("-3");
        assertThat(movs.get(1).get("valor").decimalValue()).isEqualByComparingTo("9.00");
        assertThat(saldo(a, local1())).isEqualByComparingTo("12");
        assertThat(saldo(b, local1())).isEqualByComparingTo("7");
        assertThat(promedio(a)).as("el ajuste no cambia el promedio").isEqualByComparingTo("2.00");
        assertThat(valorAcumulado(b)).isEqualByComparingTo("21.00");
        cuadra();
    }

    @Test
    void siElAjusteDejariaElSaldoEnNegativoSeRechazaTodoYSePideRepetir() {
        long a = producto(dueno(), "Ok", "1.00", 1);
        long b = producto(dueno(), "Problema", "1.00", 1);
        entrada(dueno(), local1(), linea(a, 5, "1.00"), linea(b, 10, "1.00"));
        long c = conteo(dueno(), local1());
        baja(dueno(), local1(), "Ventas durante el conteo", linea(b, 9)); // quedan 1
        contar(dueno(), c, a, 3);
        contar(dueno(), c, b, 6); // faltan 4 respecto al corte, pero solo queda 1

        Respuesta r = aprobar(dueno(), c, op());
        assertThat(r.estado()).isEqualTo(409);
        assertThat(r.cuerpo().get("detail").asString()).contains("Problema").contains("Repite el conteo");
        assertThat(saldo(a, local1())).as("tampoco se aplicó el ajuste que sí cabía").isEqualByComparingTo("5");
        assertThat(saldo(b, local1())).isEqualByComparingTo("1");
        assertThat(http.get("/api/v1/conteos/" + c, dueno()).cuerpo().get("estado").asString()).isEqualTo("ABIERTO");

        contar(dueno(), c, b, 10); // se corrige y se repite
        assertThat(aprobar(dueno(), c, op()).estado()).isEqualTo(201);
        assertThat(saldo(b, local1())).isEqualByComparingTo("1");
        cuadra();
    }

    @Test
    void aprobarDosVecesConLaMismaOperacionDevuelveElOriginalYConOtraSeRechaza() {
        long p = producto(dueno(), "Repetido", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        long c = conteo(dueno(), local1());
        contar(dueno(), c, p, 8);
        String operacion = op();
        Respuesta a = aprobar(dueno(), c, operacion);
        Respuesta b = aprobar(dueno(), c, operacion);
        assertThat(b.estado()).isEqualTo(201);
        assertThat(b.cuerpo().get("id").asLong()).isEqualTo(a.cuerpo().get("id").asLong());
        assertThat(saldo(p, local1())).isEqualByComparingTo("8");
        assertThat(aprobar(dueno(), c, op()).estado()).as("ya terminó").isEqualTo(409);
        assertThat(contar(dueno(), c, p, 1).estado()).as("ya no admite cambios").isEqualTo(409);
    }

    @Test
    void quienCuentaSinPoderAprobarEnviaYElAprobadorAplica() {
        long p = producto(dueno(), "Enviado", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        String contador = http.usuario(NEGOCIO, false, java.util.Set.of("HACER_CONTEOS", "VER_STOCK"), java.util.Set.of(local1()));
        long c = conteo(contador, local1());
        assertThat(contar(contador, c, p, 9).estado()).isEqualTo(200);
        assertThat(aprobar(contador, c, op()).estado()).as("sin permiso de aprobar").isEqualTo(403);
        assertThat(http.post("/api/v1/conteos/" + c + "/enviar", contador, null).cuerpo().get("estado").asString()).isEqualTo("ENVIADO");
        assertThat(contar(contador, c, p, 8).estado()).as("enviado: no se edita").isEqualTo(409);
        assertThat(aprobar(dueno(), c, op()).estado()).isEqualTo(201);
        assertThat(saldo(p, local1())).isEqualByComparingTo("9");
    }

    @Test
    void unConteoCancelado_NoSeAplicaNiSePuedeAprobar() {
        long p = producto(dueno(), "Cancelado", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        long c = conteo(dueno(), local1());
        contar(dueno(), c, p, 1);
        assertThat(http.post("/api/v1/conteos/" + c + "/cancelar", dueno(), null).cuerpo().get("estado").asString()).isEqualTo("CANCELADO");
        assertThat(aprobar(dueno(), c, op()).estado()).isEqualTo(409);
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
    }

    @Test
    void sumarAcumulaCadaEscaneoYLaPresentacionSeConvierte() {
        long p = producto(dueno(), "Escaneado", "1.00", 1);
        long docena = http.post("/api/v1/productos/" + p + "/presentaciones", dueno(), Map.of("nombre", "Docena", "equivalencia", 12)).cuerpo().get("presentaciones").get(0).get("id").asLong();
        long c = conteo(dueno(), local1());
        for (int i = 0; i < 3; i++) {
            http.put("/api/v1/conteos/" + c + "/lineas", dueno(), Map.of("productoId", p, "cantidad", 1, "sumar", true));
        }
        var l = http.put("/api/v1/conteos/" + c + "/lineas", dueno(), Map.of("productoId", p, "cantidad", 2, "presentacionId", docena, "sumar", true)).cuerpo().get("lineas");
        assertThat(l).hasSize(1);
        assertThat(l.get(0).get("contado").decimalValue()).as("3 unidades + 2 docenas").isEqualByComparingTo("27");
        assertThat(l.get(0).get("esperado").decimalValue()).isEqualByComparingTo("0");
        assertThat(aprobar(dueno(), c, op()).estado()).isEqualTo(201);
        assertThat(saldo(p, local1())).isEqualByComparingTo("27");
        assertThat(jdbc.sql("SELECT valor FROM movimiento_kardex WHERE tipo = 'AJUSTE_CONTEO'").query(BigDecimal.class).optional()).as("sin costo no hay valor").isEmpty();
        cuadra();
    }

    @Test
    void conLotesElConteoSeHacePorLote() {
        Map<String, Object> d = new HashMap<>(Map.of("nombre", "Con lotes", "precioSinIva", 1, "tarifaIvaId", 1, "controlaLotes", true));
        long p = http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();
        LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Guayaquil"));
        for (String[] lote : new String[][] {{"A", "10"}, {"B", "40"}}) {
            Map<String, Object> l = linea(p, 5, "1.00");
            l.put("lote", lote[0]);
            l.put("caducidad", hoy.plusDays(Integer.parseInt(lote[1])).toString());
            entrada(dueno(), local1(), l);
        }
        long a = jdbc.sql("SELECT id FROM lote WHERE codigo = 'A'").query(Long.class).single();
        long c = conteo(dueno(), local1());
        assertThat(contar(dueno(), c, p, 4).estado()).as("hay que indicar el lote").isEqualTo(400);
        var r = http.put("/api/v1/conteos/" + c + "/lineas", dueno(), Map.of("productoId", p, "loteId", a, "cantidad", 3));
        assertThat(r.cuerpo().get("lineas").get(0).get("lote").asString()).isEqualTo("A");
        assertThat(r.cuerpo().get("lineas").get(0).get("diferencia").decimalValue()).isEqualByComparingTo("-2");
        aprobar(dueno(), c, op());
        assertThat(jdbc.sql("SELECT cantidad FROM saldo WHERE lote_id = :l").param("l", a).query(BigDecimal.class).single()).isEqualByComparingTo("3");
        assertThat(saldo(p, local1())).isEqualByComparingTo("8");
        cuadra();
    }

    @Test
    void unEmpleadoSoloCuentaEnSusLocalesYNingunNegocioVeLosConteosDeOtro() {
        long otro = local2();
        String empleado = http.usuario(NEGOCIO, false, java.util.Set.of("HACER_CONTEOS"), java.util.Set.of(local1()));
        assertThat(http.post("/api/v1/conteos", empleado, Map.of("localId", otro)).estado()).isEqualTo(403);
        long c = conteo(dueno(), otro);
        assertThat(http.get("/api/v1/conteos/" + c, empleado).estado()).as("conteo de un local ajeno").isEqualTo(404);
        assertThat(http.get("/api/v1/conteos/" + c, dueno(OTRO)).estado()).isEqualTo(404);
        assertThat(http.post("/api/v1/conteos/" + c + "/aprobar", dueno(OTRO), Map.of("operacionId", op())).estado()).isEqualTo(404);
    }

    @Test
    void laListaDeConteosFiltraPorEstadoYRespetaLosLocalesDelUsuario() {
        long c1 = conteo(dueno(), local1());
        long c2 = conteo(dueno(), local2());
        assertThat(http.post("/api/v1/conteos/" + c2 + "/cancelar", dueno(), Map.of()).estado()).isEqualTo(200);
        var abiertos = http.get("/api/v1/conteos?estado=ABIERTO", dueno());
        assertThat(abiertos.estado()).isEqualTo(200);
        assertThat(abiertos.cuerpo().size()).isEqualTo(1);
        assertThat(abiertos.cuerpo().get(0).get("id").asLong()).isEqualTo(c1);
        assertThat(abiertos.cuerpo().get(0).get("lineas").size()).as("la lista no trae líneas").isZero();
        assertThat(http.get("/api/v1/conteos", dueno()).cuerpo().size()).isEqualTo(2);
        String empleado = http.usuario(NEGOCIO, false, java.util.Set.of("HACER_CONTEOS"), java.util.Set.of(local1()));
        var suyos = http.get("/api/v1/conteos", empleado);
        assertThat(suyos.cuerpo().size()).as("solo los de su local").isEqualTo(1);
        assertThat(http.get("/api/v1/conteos", dueno(OTRO)).cuerpo().size()).as("otro negocio no ve nada").isZero();
        assertThat(http.get("/api/v1/conteos", http.usuario(NEGOCIO, false, java.util.Set.of("VER_STOCK"), java.util.Set.of(local1()))).estado()).isEqualTo(403);
    }
}
