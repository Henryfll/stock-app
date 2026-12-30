package ec.stockapp.inventarioventas.soporte;

import ec.stockapp.inventarioventas.InventarioVentasApplication;
import ec.stockapp.kernel.seguridad.ClavesToken;
import ec.stockapp.kerneldatos.soporte.BaseDePruebas;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Base de las pruebas de integración de inventario-ventas: esquema propio, claves reales y token interno activo. */
@SpringBootTest(classes = InventarioVentasApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"stockapp.outbox.relevo-automatico=false", "stockapp.revision-saldos.cron=-"})
public abstract class BaseInventarioIT extends BaseDePruebas {

    protected static final String ESQUEMA = "inventario_it";
    protected static final KeyPair PAR = ClavesToken.generarPar();
    /** Clave con la que plataforma firma sus llamadas de servicio a inventario. */
    protected static final KeyPair PAR_PLATAFORMA = ClavesToken.generarPar();

    private static boolean limpio;

    /** Una sola vez por JVM: el contexto de Spring se comparte entre clases y ya migró el esquema. */
    @BeforeAll
    static synchronized void esquemaLimpio() throws SQLException {
        if (limpio) {
            return;
        }
        limpio = true;
        String url = System.getenv("STOCKAPP_TEST_DB_URL");
        if (url != null && !url.isBlank()) {
            try (Connection c = DriverManager.getConnection(url, System.getenv().getOrDefault("STOCKAPP_TEST_DB_USER", "postgres"),
                    System.getenv().getOrDefault("STOCKAPP_TEST_DB_PASSWORD", ""));
                    var st = c.createStatement()) {
                st.execute("DROP SCHEMA IF EXISTS " + ESQUEMA + " CASCADE");
            }
        }
    }

    @DynamicPropertySource
    static void ajustes(DynamicPropertyRegistry r) {
        String url = System.getenv("STOCKAPP_TEST_DB_URL");
        if (url != null && !url.isBlank()) {
            String conEsquema = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + ESQUEMA;
            r.add("spring.flyway.url", () -> conEsquema);
            r.add("spring.flyway.user", () -> System.getenv().getOrDefault("STOCKAPP_TEST_DB_USER", "postgres"));
            r.add("spring.flyway.password", () -> System.getenv().getOrDefault("STOCKAPP_TEST_DB_PASSWORD", ""));
        }
        r.add("stockapp.fotos.directorio", () -> {
            try {
                return java.nio.file.Files.createTempDirectory("fotos-it").toString();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        // La base compartida fija la URL; el esquema propio se impone con search_path en cada conexión.
        r.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + ESQUEMA);
        r.add("spring.jpa.properties.hibernate.default_schema", () -> ESQUEMA);
        r.add("spring.flyway.create-schemas", () -> "true");
        r.add("spring.flyway.schemas", () -> ESQUEMA);
        r.add("spring.flyway.default-schema", () -> ESQUEMA);
        r.add("spring.flyway.locations", () -> "classpath:db/kernel,classpath:db/migration");
        r.add("stockapp.seguridad.token-interno.claves-servicio.plataforma", () -> ClavesToken.publicaAPem((ECPublicKey) PAR_PLATAFORMA.getPublic()));
        r.add("stockapp.seguridad.token-interno.clave-publica", () -> ClavesToken.publicaAPem((ECPublicKey) PAR.getPublic()));
    }

    protected static ECPrivateKey clavePrivada() {
        return (ECPrivateKey) PAR.getPrivate();
    }
}
