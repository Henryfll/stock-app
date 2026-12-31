package ec.stockapp.kernelweb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contrato OpenAPI de un servicio, versionado en el repositorio (sección 12 de los requerimientos). Las pruebas de contrato generan el
 * documento, lo normalizan (claves ordenadas, sin la URL del servidor) y lo comparan con el guardado: si difiere, la prueba falla.
 * Para aceptar un cambio a propósito se regenera con {@code -Dstockapp.contrato.regenerar=true}.
 */
public final class ContratoOpenApi {

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    private ContratoOpenApi() {
    }

    @SuppressWarnings("unchecked")
    public static String normalizar(String json) {
        Object arbol = JSON.readValue(json, Object.class);
        if (arbol instanceof Map<?, ?> m) {
            ((Map<String, Object>) m).remove("servers");
        }
        return JSON.writeValueAsString(ordenar(arbol)) + "\n";
    }

    @SuppressWarnings("unchecked")
    private static Object ordenar(Object o) {
        if (o instanceof Map<?, ?> m) {
            Map<String, Object> salida = new LinkedHashMap<>();
            new ArrayList<>(((Map<String, Object>) m).keySet()).stream().sorted().forEach(k -> salida.put(k, ordenar(((Map<String, Object>) m).get(k))));
            return salida;
        }
        if (o instanceof List<?> l) {
            return l.stream().map(ContratoOpenApi::ordenar).toList();
        }
        return o;
    }

    /** Devuelve {@code null} si coincide con el archivo guardado (o si se regeneró); si no, el motivo del fallo. */
    public static String comparar(String generado, Path archivo) throws IOException {
        String nuevo = normalizar(generado);
        if (Boolean.getBoolean("stockapp.contrato.regenerar") || !Files.exists(archivo)) {
            Files.createDirectories(archivo.getParent());
            Files.writeString(archivo, nuevo, StandardCharsets.UTF_8);
            return null;
        }
        String guardado = Files.readString(archivo, StandardCharsets.UTF_8);
        return guardado.equals(nuevo) ? null : "El contrato OpenAPI cambió respecto de " + archivo + ". Si el cambio es intencional, regenéralo con -Dstockapp.contrato.regenerar=true y súbelo en el mismo commit.";
    }
}
