package ec.stockapp.kerneldatos.soporte;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Entrega la base de datos de las pruebas de integración. Si existe {@code STOCKAPP_TEST_DB_URL}
 * (por ejemplo {@code jdbc:postgresql://localhost:5432/stockapp_test}) la usa; si no, arranca PostgreSQL
 * con Testcontainers, que necesita Docker. Las pruebas limpian el esquema {@code public} antes de migrar.
 */
public abstract class BaseDePruebas {

    private static PostgreSQLContainer contenedor;

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        String url = System.getenv("STOCKAPP_TEST_DB_URL");
        if (url != null && !url.isBlank()) {
            registro.add("spring.datasource.url", () -> url);
            registro.add("spring.datasource.username", () -> System.getenv().getOrDefault("STOCKAPP_TEST_DB_USER", "postgres"));
            registro.add("spring.datasource.password", () -> System.getenv().getOrDefault("STOCKAPP_TEST_DB_PASSWORD", ""));
        } else {
            synchronized (BaseDePruebas.class) {
                if (contenedor == null) {
                    contenedor = new PostgreSQLContainer("postgres:17-alpine");
                    contenedor.start();
                }
            }
            registro.add("spring.datasource.url", contenedor::getJdbcUrl);
            registro.add("spring.datasource.username", contenedor::getUsername);
            registro.add("spring.datasource.password", contenedor::getPassword);
        }
        registro.add("spring.flyway.locations", () -> "classpath:db/kernel,classpath:db/prueba");
        registro.add("spring.flyway.clean-disabled", () -> "false");
        registro.add("stockapp.outbox.relevo-automatico", () -> "false");
    }
}
