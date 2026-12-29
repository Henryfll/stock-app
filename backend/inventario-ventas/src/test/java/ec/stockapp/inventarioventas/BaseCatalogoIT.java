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
        jdbc.sql("TRUNCATE codigo_barras, presentacion, producto, categoria, unidad, local, negocio_config, secuencia_codigo, tarifa_iva_ref, evento_salida, evento_procesado RESTART IDENTITY CASCADE").update();
        jdbc.sql("SET session_replication_role = origin").update();
        jdbc.sql("""
                INSERT INTO tarifa_iva_ref (id, nombre, clase, porcentaje, rige_desde, activa, reemplazada_por, version_objeto) VALUES
                (1, 'IVA 15 %', 'GRAVADA', 15.00, '2024-04-01', true, NULL, 1),
                (2, 'IVA 0 %', 'CERO', 0.00, '2000-01-01', true, NULL, 1),
                (3, 'IVA 12 %', 'GRAVADA', 12.00, '2000-01-01', true, NULL, 1),
                (4, 'IVA futuro', 'GRAVADA', 20.00, '2999-01-01', true, NULL, 1)
                """).update();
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
}
