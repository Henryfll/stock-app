package ec.stockapp.inventarioventas;

import ec.stockapp.inventarioventas.soporte.BaseInventarioIT;
import ec.stockapp.inventarioventas.soporte.Cliente;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Estado conocido para cada prueba: tarifas de IVA y dos negocios dados de alta. */
abstract class BaseCatalogoIT extends BaseInventarioIT {

    static final long NEGOCIO = 1;
    static final long OTRO = 2;

    @Value("${local.server.port}") int puerto;
    @Autowired JdbcClient jdbc;
    Cliente http;

    @BeforeEach
    void estadoInicial() {
        http = new Cliente(puerto, PAR, PAR_PLATAFORMA);
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE stock_inicial, carga_excel, devolucion_linea, devolucion, venta_anulacion, venta_linea, venta, contador_negocio, cliente, forma_pago_ref, conteo_linea, conteo, costo_completado, movimiento_kardex, documento_linea, documento, saldo, lote, producto_costo, stock_minimo, revision_saldos, codigo_barras, presentacion, producto, categoria, unidad, local, negocio_config, secuencia_codigo, tarifa_iva_ref, evento_salida, evento_procesado RESTART IDENTITY CASCADE").update();
        jdbc.sql("SET session_replication_role = origin").update();
        jdbc.sql("""
                INSERT INTO tarifa_iva_ref (id, nombre, clase, porcentaje, rige_desde, activa, reemplazada_por, version_objeto) VALUES
                (1, 'IVA 15 %', 'GRAVADA', 15.00, '2024-04-01', true, NULL, 1),
                (2, 'IVA 0 %', 'CERO', 0.00, '2000-01-01', true, NULL, 1),
                (3, 'IVA 12 %', 'GRAVADA', 12.00, '2000-01-01', true, NULL, 1),
                (4, 'IVA futuro', 'GRAVADA', 20.00, '2999-01-01', true, NULL, 1)
                """).update();
        jdbc.sql("INSERT INTO forma_pago_ref (id, nombre, activa, version_objeto) VALUES (1, 'Efectivo', true, 1), (2, 'Transferencia', true, 1), (3, 'Cheque', false, 1)").update();
        alta(NEGOCIO, "Local principal", false, "Bebidas", "Abarrotes");
        alta(OTRO, "Otro local", false);
    }

    Cliente.Respuesta alta(long negocio, String local, boolean lotes, String... categorias) {
        return http.interno("/internal/altas", http.servicio("altas"), Map.of("altaId", UUID.randomUUID().toString(), "negocioId", negocio,
                "nombreLocal", local, "controlaLotes", lotes, "categorias", java.util.List.of(categorias)));
    }

    String dueno() {
        return http.dueno(NEGOCIO);
    }

    String dueno(long negocio) {
        return http.dueno(negocio);
    }

    String con(long negocio, String... permisos) {
        return http.usuario(negocio, false, Set.of(permisos), Set.of());
    }

    long unidadU(long negocio) {
        return jdbc.sql("SELECT id FROM unidad WHERE negocio_id = :n AND abreviatura = 'u'").param("n", negocio).query(Long.class).single();
    }

    /** Crea un producto con los datos mínimos y devuelve su id. */
    long producto(String token, String nombre, String precio, long tarifa) {
        var r = http.post("/api/v1/productos", token, Map.of("nombre", nombre, "precioSinIva", new java.math.BigDecimal(precio), "tarifaIvaId", tarifa));
        if (r.estado() != 201) {
            throw new AssertionError("No se pudo crear " + nombre + ": " + r);
        }
        return r.cuerpo().get("id").asLong();
    }

    // ---------- Inventario ----------

    java.util.concurrent.atomic.AtomicInteger contadorOps = new java.util.concurrent.atomic.AtomicInteger();

    String op() {
        return UUID.randomUUID().toString();
    }

    long local1() {
        return jdbc.sql("SELECT min(id) FROM local WHERE negocio_id = 1").query(Long.class).single();
    }

    long local2() {
        return http.post("/api/v1/locales", dueno(), Map.of("nombre", "Segundo local")).cuerpo().get("id").asLong();
    }

    static Map<String, Object> linea(long producto, Object cantidad) {
        return new java.util.HashMap<>(Map.of("productoId", producto, "cantidad", new java.math.BigDecimal(cantidad.toString())));
    }

    static Map<String, Object> linea(long producto, Object cantidad, Object costo) {
        var m = linea(producto, cantidad);
        m.put("costo", new java.math.BigDecimal(costo.toString()));
        return m;
    }

    Cliente.Respuesta entrada(String token, Long local, Map<String, Object>... lineas) {
        return http.post("/api/v1/entradas", token, Map.of("operacionId", op(), "localId", local, "lineas", java.util.List.of(lineas)));
    }

    Cliente.Respuesta baja(String token, long local, String motivo, Map<String, Object>... lineas) {
        return http.post("/api/v1/bajas", token, Map.of("operacionId", op(), "localId", local, "motivo", motivo, "lineas", java.util.List.of(lineas)));
    }

    Cliente.Respuesta transferir(String token, long origen, long destino, Map<String, Object>... lineas) {
        return http.post("/api/v1/transferencias", token, Map.of("operacionId", op(), "origenId", origen, "destinoId", destino, "lineas", java.util.List.of(lineas)));
    }

    java.math.BigDecimal saldo(long producto, long local) {
        return jdbc.sql("SELECT coalesce(sum(cantidad), 0) FROM saldo WHERE negocio_id = 1 AND producto_id = :p AND local_id = :l").param("p", producto).param("l", local)
                .query(java.math.BigDecimal.class).single();
    }

    java.math.BigDecimal promedio(long producto) {
        return jdbc.sql("SELECT costo_promedio FROM producto_costo WHERE negocio_id = 1 AND producto_id = :p").param("p", producto).query(java.math.BigDecimal.class).optional().orElse(null);
    }

    java.math.BigDecimal valorAcumulado(long producto) {
        return jdbc.sql("SELECT valor_acumulado FROM producto_costo WHERE negocio_id = 1 AND producto_id = :p").param("p", producto).query(java.math.BigDecimal.class).single();
    }

    /** Los saldos y el costo siempre cuadran con el kárdex (lo que revisa la noche). */
    void cuadra() {
        var diferencias = revision.revisar();
        org.assertj.core.api.Assertions.assertThat(diferencias).as("la revisión de saldos no debe encontrar diferencias").isEmpty();
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("SELECT count(*) FROM saldo WHERE cantidad < 0").query(Long.class).single()).isZero();
    }

    @Autowired ec.stockapp.inventarioventas.inventario.RevisionDeSaldos revision;

    // ---------- Ventas ----------

    static Map<String, Object> lv(long producto, Object cantidad) {
        return new java.util.HashMap<>(Map.of("productoId", producto, "cantidad", new java.math.BigDecimal(cantidad.toString())));
    }

    static Map<String, Object> lv(long producto, Object cantidad, String tipoDescuento, Object descuento) {
        var m = lv(producto, cantidad);
        m.put("descuentoTipo", tipoDescuento);
        m.put("descuento", new java.math.BigDecimal(descuento.toString()));
        return m;
    }

    Cliente.Respuesta venta(String token, long local, Map<String, Object>... lineas) {
        return http.post("/api/v1/ventas", token, Map.of("operacionId", op(), "localId", local, "formaPagoId", 1, "lineas", java.util.List.of(lineas)));
    }

    Cliente.Respuesta anular(String token, long venta, String motivo) {
        return http.post("/api/v1/ventas/" + venta + "/anular", token, Map.of("operacionId", op(), "motivo", motivo));
    }

    Cliente.Respuesta devolver(String token, long venta, boolean regresa, String motivo, Map<String, Object>... lineas) {
        var cuerpo = new java.util.HashMap<String, Object>(Map.of("operacionId", op(), "ventaId", venta, "regresaAlStock", regresa, "lineas", java.util.List.of(lineas)));
        if (motivo != null) {
            cuerpo.put("motivo", motivo);
        }
        return http.post("/api/v1/devoluciones/clientes", token, cuerpo);
    }

    static Map<String, Object> ld(long ventaLinea, Object cantidad) {
        return Map.of("ventaLineaId", ventaLinea, "cantidad", new java.math.BigDecimal(cantidad.toString()));
    }

    /** Vendedor: vende y ve lo suyo, en el local indicado. */
    String vendedor(long local) {
        return vendedor(500, local);
    }

    String vendedor(long cuenta, long local) {
        return http.usuarioDeCuenta(cuenta, NEGOCIO, false, Set.of("REGISTRAR_VENTAS", "VER_STOCK", "GESTIONAR_CLIENTES", "REGISTRAR_DEVOLUCIONES"), Set.of(local));
    }
}
