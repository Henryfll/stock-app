package ec.stockapp.plataforma.soporte;

import ec.stockapp.plataforma.PlataformaApplication;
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

/** Base de las pruebas de integración de plataforma: esquema propio, claves reales y token interno activo. */
@SpringBootTest(classes = PlataformaApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"stockapp.outbox.relevo-automatico=false"})
public abstract class BasePlataformaIT extends BaseDePruebas {

    protected static final String ESQUEMA = "plataforma_it";
    protected static final java.nio.file.Path DIRECTORIO_EXPORTACIONES = crearDirectorio();
    protected static final KeyPair PAR = ClavesToken.generarPar();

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
        // La base compartida fija la URL; el esquema propio se impone con search_path en cada conexión.
        r.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + ESQUEMA);
        r.add("spring.jpa.properties.hibernate.default_schema", () -> ESQUEMA);
        r.add("spring.flyway.create-schemas", () -> "true");
        r.add("spring.flyway.schemas", () -> ESQUEMA);
        r.add("spring.flyway.default-schema", () -> ESQUEMA);
        r.add("spring.flyway.locations", () -> "classpath:db/kernel,classpath:db/migration");
        r.add("stockapp.integracion.clave-privada", () -> "no-se-usa-en-pruebas");
        r.add("stockapp.exportaciones.clave-firma", () -> "clave-de-pruebas-para-firmar-enlaces-0123456789");
        r.add("stockapp.exportaciones.directorio", () -> DIRECTORIO_EXPORTACIONES.toString());
        r.add("stockapp.seguridad.token-interno.clave-publica", () -> ClavesToken.publicaAPem((ECPublicKey) PAR.getPublic()));
    }

    private static java.nio.file.Path crearDirectorio() {
        try {
            return java.nio.file.Files.createTempDirectory("exportaciones-it");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    protected static ECPrivateKey clavePrivada() {
        return (ECPrivateKey) PAR.getPrivate();
    }
}
