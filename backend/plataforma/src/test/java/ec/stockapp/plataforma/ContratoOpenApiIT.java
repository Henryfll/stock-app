package ec.stockapp.plataforma;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.plataforma.soporte.BasePlataformaIT;
import ec.stockapp.kernelweb.ContratoOpenApi;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestClient;

/** Prueba de contrato: el OpenAPI generado debe ser igual al versionado en {@code contratos/openapi}. Regenerar: {@code -Dstockapp.contrato.regenerar=true}. */
@org.springframework.context.annotation.Import(ec.stockapp.plataforma.soporte.ConfiguracionDePrueba.class)
@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
class ContratoOpenApiIT extends BasePlataformaIT {

    @Value("${local.server.port}") int puerto;

    private String documento(String grupo) {
        return RestClient.builder().baseUrl("http://localhost:" + puerto).build().get().uri("/v3/api-docs/" + grupo).retrieve().body(String.class);
    }

    @Test
    void elContratoDeLaSuperficieDeNegocioYDeAdministradorNoCambiaSinQuererlo() throws Exception {
        for (String grupo : new String[] {"negocio", "admin"}) {
            String json = documento(grupo);
            if (!json.contains("\"/")) {
                continue; // este servicio no publica esa superficie
            }
            // el repositorio se ve desde la carpeta del módulo al correr con Maven
            Path archivo = Path.of("..", "contratos", "openapi", "plataforma-" + grupo + ".json").toAbsolutePath().normalize();
            assertThat(ContratoOpenApi.comparar(json, archivo)).isNull();
        }
    }
}
