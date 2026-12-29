package ec.stockapp.auditorianotificaciones;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.kerneldatos.soporte.BaseDePruebas;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** El servicio arranca, migra su esquema y registra los componentes comunes. */
@SpringBootTest
class ArranqueIT extends BaseDePruebas {

    @DynamicPropertySource
    static void ajustes(DynamicPropertyRegistry registro) {
        // Pruebas: esquema public y sin esquema por defecto de Hibernate; el token interno se prueba en kernel-web.
        registro.add("spring.jpa.properties.hibernate.default_schema", () -> "public");
        registro.add("spring.flyway.schemas", () -> "public");
        registro.add("spring.flyway.default-schema", () -> "public");
        registro.add("spring.flyway.locations", () -> "classpath:db/kernel,classpath:db/migration");
        registro.add("spring.flyway.url", () -> System.getenv().getOrDefault("STOCKAPP_TEST_DB_URL", ""));
        registro.add("spring.flyway.user", () -> System.getenv().getOrDefault("STOCKAPP_TEST_DB_USER", "postgres"));
        registro.add("spring.flyway.password", () -> System.getenv().getOrDefault("STOCKAPP_TEST_DB_PASSWORD", ""));
        registro.add("stockapp.seguridad.token-interno.habilitado", () -> "false");
    }

    @Autowired
    ApplicationContext contexto;

    @Test
    void arrancaConLosComponentesComunes() {
        assertThat(contexto.getBeanNamesForType(ec.stockapp.kerneldatos.outbox.BandejaDeSalida.class)).hasSize(1);
        assertThat(contexto.getBeanNamesForType(ec.stockapp.kerneldatos.consumo.ConsumidorIdempotente.class)).hasSize(1);
    }
}
