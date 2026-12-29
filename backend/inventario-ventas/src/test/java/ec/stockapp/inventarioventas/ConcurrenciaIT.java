package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** Concurrencia real contra PostgreSQL: el stock nunca queda negativo y los saldos siempre cuadran con el kárdex. */
class ConcurrenciaIT extends BaseCatalogoIT {

    private <T> List<T> enParalelo(int hilos, List<Callable<T>> tareas) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        try {
            List<Future<T>> futuros = new ArrayList<>();
            for (var t : tareas) {
                futuros.add(pool.submit(t));
            }
            List<T> resultados = new ArrayList<>();
            for (var f : futuros) {
                resultados.add(f.get());
            }
            return resultados;
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void treintaBajasSimultaneasSobreDiezUnidadesAceptanExactamenteDiez() throws Exception {
        long p = producto(dueno(), "Escaso", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 10, "1.00"));
        String token = dueno();
        long local = local1();
        List<Callable<Respuesta>> tareas = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tareas.add(() -> baja(token, local, "Carrera", linea(p, 1)));
        }
        var respuestas = enParalelo(15, tareas);

        assertThat(respuestas.stream().filter(r -> r.estado() == 201).count()).isEqualTo(10);
        assertThat(respuestas.stream().filter(r -> r.estado() == 409 && "STOCK_INSUFICIENTE".equals(r.codigo())).count()).isEqualTo(20);
        assertThat(saldo(p, local1())).isZero();
        assertThat(jdbc.sql("SELECT coalesce(sum(cantidad), 0) FROM movimiento_kardex WHERE producto_id = :p").param("p", p).query(BigDecimal.class).single()).isEqualByComparingTo("0");
        cuadra();
    }

    @Test
    void variosLotesYSalidasSimultaneasNuncaSobreventan() throws Exception {
        Map<String, Object> d = new HashMap<>(Map.of("nombre", "Con lotes", "precioSinIva", 1, "tarifaIvaId", 1, "controlaLotes", true));
        long p = http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();
        LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Guayaquil"));
        for (int i = 0; i < 3; i++) {
            Map<String, Object> l = linea(p, 7, "1.00");
            l.put("lote", "L" + i);
            l.put("caducidad", hoy.plusDays(10 + i).toString());
            entrada(dueno(), local1(), l);
        }
        String token = dueno();
        long local = local1();
        List<Callable<Respuesta>> tareas = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            tareas.add(() -> baja(token, local, "Carrera", linea(p, 2)));
        }
        var respuestas = enParalelo(12, tareas);

        assertThat(respuestas.stream().filter(r -> r.estado() == 201).count()).as("21 unidades alcanzan para 10 bajas de 2").isEqualTo(10);
        assertThat(saldo(p, local1())).isEqualByComparingTo("1");
        cuadra();
    }

    @Test
    void transferenciasCruzadasConLineasEnOrdenOpuestoNoSeInterbloquean() throws Exception {
        long a = producto(dueno(), "Producto A", "1.00", 1);
        long b = producto(dueno(), "Producto B", "1.00", 1);
        long l1 = local1();
        long l2 = local2();
        entrada(dueno(), l1, linea(a, 100, "1.00"), linea(b, 100, "1.00"));
        entrada(dueno(), l2, linea(a, 100, "1.00"), linea(b, 100, "1.00"));
        String token = dueno();
        List<Callable<Respuesta>> tareas = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            final boolean ida = i % 2 == 0;
            final boolean ab = i % 4 < 2;
            tareas.add(() -> transferir(token, ida ? l1 : l2, ida ? l2 : l1, ab ? linea(a, 1) : linea(b, 1), ab ? linea(b, 1) : linea(a, 1)));
        }
        var respuestas = enParalelo(16, tareas);

        assertThat(respuestas).allSatisfy(r -> assertThat(r.estado()).as(String.valueOf(r.cuerpo())).isEqualTo(201));
        assertThat(saldo(a, l1).add(saldo(a, l2))).isEqualByComparingTo("200");
        assertThat(saldo(b, l1).add(saldo(b, l2))).isEqualByComparingTo("200");
        cuadra();
    }

    @Test
    void entradasYBajasMezcladasDejanElSaldoExactoYElCostoCoherente() throws Exception {
        long p = producto(dueno(), "Mezcla", "1.00", 1);
        entrada(dueno(), local1(), linea(p, 1000, "2.00"));
        String token = dueno();
        long local = local1();
        List<Callable<Respuesta>> tareas = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            final int n = i;
            tareas.add(() -> n % 3 == 0 ? entrada(token, local, linea(p, 5, "4.00")) : baja(token, local, "Mezcla", linea(p, 2)));
        }
        var respuestas = enParalelo(16, tareas);

        assertThat(respuestas).allSatisfy(r -> assertThat(r.estado()).isEqualTo(201));
        assertThat(saldo(p, local1())).as("1000 + 20×5 − 40×2").isEqualByComparingTo("1020");
        cuadra();
    }

    @Test
    void unaSecuenciaAleatoriaDeOperacionesSiempreCuadra() {
        Random azar = new Random(20270301L);
        long[] productos = {producto(dueno(), "Aleatorio 1", "1.00", 1), producto(dueno(), "Aleatorio 2", "1.00", 1), producto(dueno(), "Aleatorio 3", "1.00", 1)};
        long[] locales = {local1(), local2()};
        BigDecimal[][] modelo = new BigDecimal[3][2];
        for (var fila : modelo) {
            java.util.Arrays.fill(fila, BigDecimal.ZERO);
        }
        String token = dueno();
        for (int paso = 0; paso < 250; paso++) {
            int p = azar.nextInt(3);
            int l = azar.nextInt(2);
            BigDecimal q = BigDecimal.valueOf(1 + azar.nextInt(9));
            switch (azar.nextInt(4)) {
                case 0 -> {
                    Respuesta r = azar.nextBoolean() ? entrada(token, locales[l], linea(productos[p], q, BigDecimal.valueOf(1 + azar.nextInt(5)))) : entrada(token, locales[l], linea(productos[p], q));
                    assertThat(r.estado()).isEqualTo(201);
                    modelo[p][l] = modelo[p][l].add(q);
                }
                case 1 -> {
                    Respuesta r = baja(token, locales[l], "Aleatoria", linea(productos[p], q));
                    if (modelo[p][l].compareTo(q) >= 0) {
                        assertThat(r.estado()).isEqualTo(201);
                        modelo[p][l] = modelo[p][l].subtract(q);
                    } else {
                        assertThat(r.estado()).as("sin stock suficiente").isEqualTo(409);
                    }
                }
                case 2 -> {
                    Respuesta r = transferir(token, locales[l], locales[1 - l], linea(productos[p], q));
                    if (modelo[p][l].compareTo(q) >= 0) {
                        assertThat(r.estado()).isEqualTo(201);
                        modelo[p][l] = modelo[p][l].subtract(q);
                        modelo[p][1 - l] = modelo[p][1 - l].add(q);
                    } else {
                        assertThat(r.estado()).isEqualTo(409);
                    }
                }
                default -> {
                    long c = http.post("/api/v1/conteos", token, Map.of("localId", locales[l])).cuerpo().get("id").asLong();
                    BigDecimal contado = BigDecimal.valueOf(azar.nextInt(15));
                    http.put("/api/v1/conteos/" + c + "/lineas", token, Map.of("productoId", productos[p], "cantidad", contado));
                    assertThat(http.post("/api/v1/conteos/" + c + "/aprobar", token, Map.of("operacionId", op())).estado()).isEqualTo(201);
                    modelo[p][l] = contado;
                }
            }
            if (paso % 50 == 49) {
                cuadra();
            }
        }
        for (int p = 0; p < 3; p++) {
            for (int l = 0; l < 2; l++) {
                assertThat(saldo(productos[p], locales[l])).as("producto " + p + " local " + l).isEqualByComparingTo(modelo[p][l]);
            }
            assertThat(valorAcumulado(productos[p]).signum()).as("el valor acumulado nunca es negativo").isGreaterThanOrEqualTo(0);
        }
        cuadra();
    }

    @Test
    void ventasDevolucionesYAnulacionesAleatoriasSiempreCuadran() {
        Random azar = new Random(20270302L);
        long[] productos = {producto(dueno(), "Venta 1", "5.00", 1), producto(dueno(), "Venta 2", "7.50", 2)};
        long local = local1();
        String token = dueno();
        int[] stock = {0, 0};
        entrada(token, local, linea(productos[0], 200, "2.00"), linea(productos[1], 200, "3.00"));
        stock[0] = 200;
        stock[1] = 200;
        List<long[]> vendidas = new ArrayList<>(); // {ventaId, producto, lineaId, cantidad, devuelta, anulada}
        for (int paso = 0; paso < 200; paso++) {
            switch (azar.nextInt(4)) {
                case 0, 1 -> {
                    int p = azar.nextInt(2);
                    int q = 1 + azar.nextInt(6);
                    Respuesta r = venta(token, local, lv(productos[p], q));
                    if (stock[p] >= q) {
                        assertThat(r.estado()).isEqualTo(201);
                        stock[p] -= q;
                        vendidas.add(new long[] {r.cuerpo().get("id").asLong(), p, r.cuerpo().get("lineas").get(0).get("id").asLong(), q, 0, 0});
                    } else {
                        assertThat(r.estado()).isEqualTo(409);
                    }
                }
                case 2 -> {
                    if (vendidas.isEmpty()) {
                        continue;
                    }
                    long[] v = vendidas.get(azar.nextInt(vendidas.size()));
                    int q = 1 + azar.nextInt((int) v[3]);
                    boolean regresa = azar.nextBoolean();
                    Respuesta r = devolver(token, v[0], regresa, regresa ? null : "Merma", ld(v[2], q));
                    if (v[5] == 0 && v[3] - v[4] >= q) {
                        assertThat(r.estado()).isEqualTo(201);
                        v[4] += q;
                        if (regresa) {
                            stock[(int) v[1]] += q;
                        }
                    } else {
                        assertThat(r.estado()).isEqualTo(409);
                    }
                }
                default -> {
                    if (vendidas.isEmpty()) {
                        continue;
                    }
                    long[] v = vendidas.get(azar.nextInt(vendidas.size()));
                    Respuesta r = anular(token, v[0], "Aleatoria");
                    if (v[5] == 0 && v[4] == 0) {
                        assertThat(r.estado()).isEqualTo(201);
                        v[5] = 1;
                        stock[(int) v[1]] += (int) v[3];
                    } else {
                        assertThat(r.estado()).isEqualTo(409);
                    }
                }
            }
            if (paso % 40 == 39) {
                cuadra();
            }
        }
        assertThat(saldo(productos[0], local)).isEqualByComparingTo(BigDecimal.valueOf(stock[0]));
        assertThat(saldo(productos[1], local)).isEqualByComparingTo(BigDecimal.valueOf(stock[1]));
        cuadra();
        assertThat(jdbc.sql("SELECT count(*) FROM venta v WHERE numero <> (SELECT count(*) FROM venta w WHERE w.id <= v.id)").query(Long.class).single()).as("numeración sin huecos").isZero();
    }
}
