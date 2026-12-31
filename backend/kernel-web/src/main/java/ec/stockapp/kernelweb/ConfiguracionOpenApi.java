package ec.stockapp.kernelweb;

import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * Hace que el OpenAPI sirva para generar clientes tipados: operaciones con nombre único ({@code controlador + método}), etiquetas legibles,
 * el cuerpo de error común (RFC 9457 con {@code code}) como respuesta por defecto y la nota de autenticación. Solo actúa si el contrato está habilitado.
 */
@org.springframework.boot.autoconfigure.AutoConfiguration
@ConditionalOnClass(OpenApiCustomizer.class)
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class ConfiguracionOpenApi {

    private static String sinPrefijo(String controlador) {
        String base = controlador.startsWith("Controlador") ? controlador.substring("Controlador".length()) : controlador;
        return base.isEmpty() ? controlador : Character.toLowerCase(base.charAt(0)) + base.substring(1);
    }

    private static OperationCustomizer nombresDeOperacion() {
        return (Operation operacion, org.springframework.web.method.HandlerMethod metodo) -> {
            String controlador = sinPrefijo(metodo.getBeanType().getSimpleName());
            String nombre = metodo.getMethod().getName();
            operacion.setOperationId(controlador + Character.toUpperCase(nombre.charAt(0)) + nombre.substring(1));
            operacion.setTags(java.util.List.of(controlador));
            operacion.setResponses(operacion.getResponses() == null ? new ApiResponses() : operacion.getResponses());
            // springdoc publica las respuestas como `*/*` y los generadores de clientes las tratarían como archivos: aquí son JSON,
            // salvo las que de verdad devuelven bytes (fotos, plantillas, archivos).
            operacion.getResponses().values().forEach(r -> {
                var contenido = r.getContent();
                if (contenido != null && contenido.containsKey("*/*") && contenido.get("*/*").getSchema() != null) {
                    var esquema = contenido.get("*/*").getSchema();
                    boolean binario = "string".equals(esquema.getType()) && ("byte".equals(esquema.getFormat()) || "binary".equals(esquema.getFormat()));
                    if (!binario) {
                        var json = new Content();
                        json.addMediaType("application/json", contenido.get("*/*"));
                        contenido.entrySet().stream().filter(e -> !e.getKey().equals("*/*")).forEach(e -> json.addMediaType(e.getKey(), e.getValue()));
                        r.setContent(json);
                    }
                }
            });
            operacion.getResponses().addApiResponse("default", new ApiResponse().description("Error: cuerpo común con el código de la regla de negocio en `code`")
                    .content(new Content().addMediaType("application/problem+json", new MediaType().schema(new Schema<>().$ref("#/components/schemas/Problema")))));
            return operacion;
        };
    }

    private static OpenApiCustomizer contratoComun(String servicio) {
        return api -> {
            api.getInfo().setTitle("Stock App - " + servicio);
            api.getInfo().setVersion("1");
            api.getInfo().setDescription("Contrato de la API detrás del gateway. La autenticación es una cookie de sesión que pone el gateway al iniciar sesión; el servicio recibe el contexto del usuario "
                    + "por un token interno firmado, así que los clientes nunca lo envían. Los errores usan el cuerpo `Problema`.");
            api.getComponents().addSchemas("Problema", new ObjectSchema()
                    .addProperty("type", new StringSchema()).addProperty("title", new StringSchema().description("Nombre del código de error"))
                    .addProperty("status", new Schema<Integer>().type("integer")).addProperty("detail", new StringSchema().description("Mensaje para mostrar al usuario"))
                    .addProperty("instance", new StringSchema()).addProperty("code", new StringSchema().description("Código estable de la regla de negocio"))
                    .addProperty("errores", new ArraySchema().items(new ObjectSchema().addProperty("campo", new StringSchema()).addProperty("mensaje", new StringSchema()))
                            .description("Detalle por campo en errores de validación")).addProperty("productoId", new Schema<Long>().type("integer").format("int64").description("STOCK_INSUFICIENTE: producto sin stock"))
                    .addProperty("disponible", new Schema<java.math.BigDecimal>().type("number").description("STOCK_INSUFICIENTE: cantidad que sí hay en el local")));
        };
    }

    /** Un documento para la PWA ({@code /api}) y otro para el panel ({@code /admin/api}); lo interno nunca se publica. */
    @Bean
    GroupedOpenApi grupoNegocio(@Value("${spring.application.name:servicio}") String servicio) {
        return GroupedOpenApi.builder().group("negocio").pathsToMatch("/api/**").addOpenApiCustomizer(contratoComun(servicio)).addOperationCustomizer(nombresDeOperacion()).build();
    }

    @Bean
    GroupedOpenApi grupoAdmin(@Value("${spring.application.name:servicio}") String servicio) {
        return GroupedOpenApi.builder().group("admin").pathsToMatch("/admin/api/**").addOpenApiCustomizer(contratoComun(servicio)).addOperationCustomizer(nombresDeOperacion()).build();
    }
}
