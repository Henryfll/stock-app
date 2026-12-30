package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * RNF-02/03: respuestas por debajo de 500 ms en el percentil 95 con 2.000 productos y 50.000 movimientos. No corre en la compilación normal:
 * {@code -Dstockapp.carga=true}. Mide el servicio de inventario con la base real, sin el salto del gateway (que suma poco: va en memoria);
 * el informe queda en {@code target/carga-informe.txt}. La prueba definitiva con k6 y los dos réplicas va contra el entorno de preproducción.
 */
@EnabledIfSystemProperty(named = "stockapp.carga", matches = "true")
class CargaDeRendimientoIT extends BaseCatalogoIT {

    static final int PRODUCTOS = 2000;
    static final int HILOS = 8;
    static final int SEGUNDOS = Integer.getInteger("stockapp.carga.segundos", 30);

    record Medida(String ruta, long nanos, boolean ok, int estado) {
    }

    @Test
    void elP95DeLasRutasCalientesQuedaBajoMedioSegundo() throws Exception {
        String dueno = dueno();
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < PRODUCTOS; i++) {
            ids.add(producto(dueno, "Producto de carga " + i + (i % 7 == 0 ? " café" : ""), "1.50", 1));
        }
        // 250 entradas de 200 líneas = 50.000 movimientos
        for (int sorteo = 0; sorteo < 25; sorteo++) {
            for (int bloque = 0; bloque < PRODUCTOS; bloque += 200) {
                List<Map<String, Object>> lineas = new ArrayList<>();
                for (int k = bloque; k < bloque + 200; k++) {
                    lineas.add(linea(ids.get(k), 100, "0.80"));
                }
                var r = http.post("/api/v1/entradas", dueno, Map.of("operacionId", op(), "localId", local1(), "lineas", lineas));
                assertThat(r.estado()).isEqualTo(201);
            }
        }
        assertThat(jdbc.sql("SELECT count(*) FROM movimiento_kardex").query(Long.class).single()).isEqualTo(50_000);
        // Los tokens internos duran 45 s: se emite uno por petición, como hace el gateway.

        List<Medida> medidas = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean seguir = new AtomicBoolean(true);
        var pool = Executors.newFixedThreadPool(HILOS);
        List<Callable<Void>> tareas = new ArrayList<>();
        for (int h = 0; h < HILOS; h++) {
            tareas.add(() -> {
                var azar = ThreadLocalRandom.current();
                while (seguir.get()) {
                    long producto = ids.get(azar.nextInt(PRODUCTOS));
                    int dado = azar.nextInt(100);
                    long t0 = System.nanoTime();
                    String ruta;
                    int estado;
                    if (dado < 40) {
                        ruta = "POST /ventas";
                        estado = http.post("/api/v1/ventas", vendedor(local1()), Map.of("operacionId", op(), "localId", local1(), "formaPagoId", 1, "lineas", List.of(lv(producto, 1)))).estado();
                    } else if (dado < 65) {
                        ruta = "GET /productos?q=";
                        estado = http.get("/api/v1/productos?q=caf%C3%A9", vendedor(local1())).estado();
                    } else if (dado < 85) {
                        ruta = "GET /stock/productos/{id}";
                        estado = http.get("/api/v1/stock/productos/" + producto, vendedor(local1())).estado();
                    } else if (dado < 95) {
                        ruta = "GET /kardex";
                        estado = http.get("/api/v1/kardex?productoId=" + producto, vendedor(local1())).estado();
                    } else {
                        ruta = "GET /panel";
                        estado = http.get("/api/v1/panel", dueno()).estado();
                    }
                    medidas.add(new Medida(ruta, System.nanoTime() - t0, estado < 400, estado));
                }
                return null;
            });
        }
        var futuros = new ArrayList<java.util.concurrent.Future<Void>>();
        for (var t : tareas) {
            futuros.add(pool.submit(t));
        }
        Thread.sleep(SEGUNDOS * 1000L);
        seguir.set(false);
        for (var f : futuros) {
            f.get();
        }
        pool.shutdown();

        StringBuilder informe = new StringBuilder("Carga: " + PRODUCTOS + " productos, 50.000 movimientos, " + HILOS + " hilos, " + SEGUNDOS + " s, " + medidas.size() + " peticiones\n");
        var porRuta = new java.util.TreeMap<String, List<Long>>();
        long errores = 0;
        var fallos = new java.util.TreeMap<String, Integer>();
        for (Medida m : medidas) {
            porRuta.computeIfAbsent(m.ruta(), k -> new ArrayList<>()).add(m.nanos());
            errores += m.ok() ? 0 : 1;
            if (!m.ok()) {
                fallos.merge(m.ruta() + " -> " + m.estado(), 1, Integer::sum);
            }
        }
        double peorP95 = 0;
        for (var e : porRuta.entrySet()) {
            Collections.sort(e.getValue());
            double p95 = e.getValue().get((int) Math.min(e.getValue().size() - 1, e.getValue().size() * 0.95)) / 1e6;
            double p50 = e.getValue().get(e.getValue().size() / 2) / 1e6;
            peorP95 = Math.max(peorP95, p95);
            informe.append(String.format("%-28s n=%6d  p50=%7.1f ms  p95=%7.1f ms  máx=%7.1f ms%n", e.getKey(), e.getValue().size(), p50, p95, e.getValue().get(e.getValue().size() - 1) / 1e6));
        }
        informe.append("Errores (HTTP >= 400): ").append(errores).append(' ').append(fallos).append('\n');
        System.out.println(informe);
        Files.writeString(Path.of("target/carga-informe.txt"), informe.toString());

        assertThat(errores).as("errores bajo carga").isZero();
        assertThat(peorP95).as("p95 de la peor ruta en ms").isLessThan(500);
        cuadra();
    }
}
