package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** El alta inicial del catálogo (paso 3 del alta de negocio) y los locales. */
class AltaYLocalesIT extends BaseCatalogoIT {

    @Test
    void elAltaDejaLasUnidadesComunesLasCategoriasSugeridasYElPrimerLocal() {
        assertThat(jdbc.sql("SELECT abreviatura FROM unidad WHERE negocio_id = 1 ORDER BY id").query(String.class).list())
                .containsExactly("u", "kg", "lb", "l", "caja", "doc", "m");
        assertThat(jdbc.sql("SELECT nombre FROM categoria WHERE negocio_id = 1 ORDER BY nombre").query(String.class).list()).containsExactly("Abarrotes", "Bebidas");
        assertThat(jdbc.sql("SELECT nombre FROM local WHERE negocio_id = 1").query(String.class).list()).containsExactly("Local principal");
        assertThat(jdbc.sql("SELECT tipo FROM evento_salida WHERE negocio_id = 1").query(String.class).list()).containsExactly("LocalCreado");
    }

    @Test
    void repetirLaMismaAltaNoDuplicaNadaYOtraAltaParaElMismoNegocioSeRechaza() {
        UUID alta = UUID.randomUUID();
        Map<String, Object> cuerpo = Map.of("altaId", alta.toString(), "negocioId", 7, "nombreLocal", "Centro", "controlaLotes", true, "categorias", List.of("Lácteos"));
        Respuesta primera = http.interno("/internal/altas", http.servicio("altas"), cuerpo);
        Respuesta repetida = http.interno("/internal/altas", http.servicio("altas"), cuerpo);

        assertThat(primera.estado()).isEqualTo(200);
        assertThat(primera.cuerpo().get("yaExistia").asBoolean()).isFalse();
        assertThat(repetida.cuerpo().get("yaExistia").asBoolean()).isTrue();
        assertThat(repetida.cuerpo().get("localId").asLong()).isEqualTo(primera.cuerpo().get("localId").asLong());
        assertThat(jdbc.sql("SELECT count(*) FROM local WHERE negocio_id = 7").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM unidad WHERE negocio_id = 7").query(Long.class).single()).isEqualTo(7);
        assertThat(jdbc.sql("SELECT controla_lotes_inicial FROM negocio_config WHERE negocio_id = 7").query(Boolean.class).single()).isTrue();

        Respuesta otra = http.interno("/internal/altas", http.servicio("altas"),
                Map.of("altaId", UUID.randomUUID().toString(), "negocioId", 7, "nombreLocal", "Otro", "controlaLotes", false, "categorias", List.of()));
        assertThat(otra.estado()).isEqualTo(409);
    }

    @Test
    void elAltaSoloLaPideUnServicioConLaOperacionYLaClaveCorrectas() {
        Map<String, Object> cuerpo = Map.of("altaId", UUID.randomUUID().toString(), "negocioId", 8, "nombreLocal", "X", "controlaLotes", false, "categorias", List.of());
        assertThat(http.interno("/internal/altas", null, cuerpo).estado()).isEqualTo(401);
        assertThat(http.interno("/internal/altas", http.servicio("eventos"), cuerpo).estado()).as("sin la operación altas").isEqualTo(403);
        assertThat(http.interno("/internal/altas", "token-inventado", cuerpo).estado()).isEqualTo(401);
        assertThat(http.post("/internal/altas", dueno(), cuerpo).estado()).as("un usuario no entra a /internal").isIn(401, 403);
        assertThat(jdbc.sql("SELECT count(*) FROM local WHERE negocio_id = 8").query(Long.class).single()).isZero();
    }

    @Test
    void crearEditarYDesactivarUnLocalPublicaSusEventos() {
        Respuesta creado = http.post("/api/v1/locales", dueno(), Map.of("nombre", "Sucursal Norte", "direccion", "Av. 10", "telefono", "022222222", "codigoSri", "002"));
        assertThat(creado.estado()).isEqualTo(200);
        long id = creado.cuerpo().get("id").asLong();

        Respuesta editado = http.put("/api/v1/locales/" + id, dueno(), Map.of("nombre", "Sucursal Norte 2", "codigoSri", "002"));
        assertThat(editado.cuerpo().get("nombre").asString()).isEqualTo("Sucursal Norte 2");
        assertThat(editado.cuerpo().get("version").asLong()).isEqualTo(2);

        Respuesta desactivado = http.post("/api/v1/locales/" + id + "/desactivar", dueno(), null);
        assertThat(desactivado.cuerpo().get("activo").asBoolean()).isFalse();
        assertThat(http.post("/api/v1/locales/" + id + "/desactivar", dueno(), null).estado()).as("repetir no falla").isEqualTo(200);
        assertThat(http.post("/api/v1/locales/" + id + "/reactivar", dueno(), null).cuerpo().get("activo").asBoolean()).isTrue();

        // Identidad guarda la última versión de cada local: las versiones suben y no se repiten.
        assertThat(jdbc.sql("SELECT tipo || ':' || version_objeto || ':' || (datos->>'activo') FROM evento_salida WHERE (datos->>'localId')::bigint = :id ORDER BY version_objeto")
                .param("id", id).query(String.class).list())
                .containsExactly("LocalCreado:1:true", "LocalActualizado:2:true", "LocalDesactivado:3:false", "LocalActualizado:4:true");
        assertThat(jdbc.sql("SELECT datos->>'accion' FROM evento_salida WHERE tipo = 'AccionRegistrada' ORDER BY creado_en").query(String.class).list())
                .contains("LOCAL_CREADO", "LOCAL_EDITADO", "LOCAL_DESACTIVADO", "LOCAL_REACTIVADO");
    }

    @Test
    void losDatosDelLocalSeValidan() {
        assertThat(http.post("/api/v1/locales", dueno(), Map.of("nombre", " ")).estado()).isEqualTo(400);
        assertThat(http.post("/api/v1/locales", dueno(), Map.of("nombre", "Con SRI malo", "codigoSri", "12")).estado()).isEqualTo(400);
        assertThat(http.post("/api/v1/locales", dueno(), Map.of("nombre", "local PRINCIPAL")).estado()).as("el nombre no se repite aunque cambien las mayúsculas").isEqualTo(409);
        assertThat(http.put("/api/v1/locales/999", dueno(), Map.of("nombre", "X")).estado()).isEqualTo(404);
    }

    @Test
    void soloQuienAdministraLocalesLosCreaYCadaUsuarioVeSoloLosSuyos() {
        long segundo = http.post("/api/v1/locales", dueno(), Map.of("nombre", "Segundo")).cuerpo().get("id").asLong();
        long primero = jdbc.sql("SELECT min(id) FROM local WHERE negocio_id = 1").query(Long.class).single();

        String vendedor = http.usuario(NEGOCIO, false, java.util.Set.of("REGISTRAR_VENTAS"), java.util.Set.of(segundo));
        assertThat(http.post("/api/v1/locales", vendedor, Map.of("nombre", "No debería")).estado()).isEqualTo(403);
        assertThat(http.post("/api/v1/locales/" + segundo + "/desactivar", vendedor, null).estado()).isEqualTo(403);

        Respuesta lista = http.get("/api/v1/locales", vendedor);
        assertThat(lista.cuerpo()).hasSize(1);
        assertThat(lista.cuerpo().get(0).get("id").asLong()).isEqualTo(segundo);
        assertThat(http.get("/api/v1/locales", dueno()).cuerpo()).hasSize(2);
        assertThat(primero).isNotEqualTo(segundo);
    }

    @Test
    void ningunaRutaDelNegocioSirveSinSesionNiAUnAdministrador() {
        for (String ruta : List.of("/api/v1/locales", "/api/v1/productos", "/api/v1/categorias", "/api/v1/unidades", "/api/v1/tarifas-iva")) {
            assertThat(http.get(ruta, null).estado()).as(ruta).isEqualTo(401);
        }
    }
}
