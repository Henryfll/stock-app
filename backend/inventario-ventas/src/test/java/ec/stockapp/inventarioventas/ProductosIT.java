package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Productos, precios con IVA, costos, presentaciones y duplicado. */
class ProductosIT extends BaseCatalogoIT {

    private static Map<String, Object> datos(String nombre, String precio, long tarifa) {
        Map<String, Object> m = new HashMap<>();
        m.put("nombre", nombre);
        m.put("precioSinIva", new BigDecimal(precio));
        m.put("tarifaIvaId", tarifa);
        return m;
    }

    @Test
    void elPrecioFinalSumaElIvaYRedondeaAlCentavo() {
        Respuesta a = http.post("/api/v1/productos", dueno(), datos("Arroz 1 kg", "10.00", 1));
        Respuesta b = http.post("/api/v1/productos", dueno(), datos("Caramelo", "3.33", 1));
        Respuesta c = http.post("/api/v1/productos", dueno(), datos("Pan", "0.20", 2));

        assertThat(a.estado()).isEqualTo(201);
        assertThat(a.cuerpo().get("precioFinal").decimalValue()).isEqualByComparingTo("11.50");
        assertThat(a.cuerpo().get("tarifaIvaPorcentaje").decimalValue()).isEqualByComparingTo("15");
        assertThat(b.cuerpo().get("precioFinal").decimalValue()).as("3,33 + 0,4995 → 0,50").isEqualByComparingTo("3.83");
        assertThat(c.cuerpo().get("precioFinal").decimalValue()).isEqualByComparingTo("0.20");
    }

    @Test
    void sinUnidadNiCategoriaSeUsaLaUnidadYQuedaSinCategoria() {
        Respuesta r = http.post("/api/v1/productos", dueno(), datos("Sal", "1.00", 2));
        assertThat(r.cuerpo().get("unidad").asString()).isEqualTo("u");
        assertThat(r.cuerpo().get("categoriaId")).isNull();
        assertThat(r.cuerpo().get("codigoPrincipal").asString()).isEqualTo("P000001");
        assertThat(http.post("/api/v1/productos", dueno(), datos("Azúcar", "1.00", 2)).cuerpo().get("codigoPrincipal").asString()).isEqualTo("P000002");
    }

    @Test
    void losDatosObligatoriosYSusLimitesSeValidan() {
        assertThat(http.post("/api/v1/productos", dueno(), Map.of("precioSinIva", 1, "tarifaIvaId", 1)).estado()).as("sin nombre").isEqualTo(400);
        assertThat(http.post("/api/v1/productos", dueno(), Map.of("nombre", "X", "tarifaIvaId", 1)).estado()).as("sin precio").isEqualTo(400);
        assertThat(http.post("/api/v1/productos", dueno(), datos("X", "-1", 1)).estado()).as("precio negativo").isEqualTo(400);
        assertThat(http.post("/api/v1/productos", dueno(), datos("X", "1.234", 1)).estado()).as("más de 2 decimales").isEqualTo(400);
        assertThat(http.post("/api/v1/productos", dueno(), datos("X", "1.00", 99)).estado()).as("tarifa inexistente").isEqualTo(400);
        assertThat(http.post("/api/v1/productos", dueno(), datos("X", "1.00", 4)).estado()).as("tarifa que aún no rige").isEqualTo(400);
        Map<String, Object> mala = datos("X", "1.00", 1);
        mala.put("categoriaId", 12345);
        assertThat(http.post("/api/v1/productos", dueno(), mala).estado()).isEqualTo(400);
        mala.remove("categoriaId");
        mala.put("unidadId", 12345);
        assertThat(http.post("/api/v1/productos", dueno(), mala).estado()).isEqualTo(400);
        assertThat(jdbc.sql("SELECT count(*) FROM producto").query(Long.class).single()).isZero();
    }

    @Test
    void soloQuienVeCostosLosLeeYLosEscribe() {
        String sinCostos = con(NEGOCIO, "GESTIONAR_PRODUCTOS");
        Map<String, Object> conCosto = datos("Leche", "1.00", 1);
        conCosto.put("costo", new BigDecimal("0.70"));

        assertThat(http.post("/api/v1/productos", sinCostos, conCosto).estado()).isEqualTo(403);
        long id = http.post("/api/v1/productos", dueno(), conCosto).cuerpo().get("id").asLong();

        assertThat(http.get("/api/v1/productos/" + id, dueno()).cuerpo().get("costo").decimalValue()).isEqualByComparingTo("0.70");
        Respuesta oculto = http.get("/api/v1/productos/" + id, sinCostos);
        assertThat(oculto.cuerpo().has("costo")).as("el campo ni siquiera viaja").isFalse();
        assertThat(http.get("/api/v1/productos?q=leche", sinCostos).cuerpo().get("items").get(0).has("costo")).isFalse();
        assertThat(http.get("/api/v1/codigos/P000001", sinCostos).cuerpo().has("costo")).isFalse();
        assertThat(http.get("/api/v1/codigos/P000001", dueno()).cuerpo().has("costo")).isTrue();
    }

    @Test
    void editarPidePermisoSoloParaLoQueRealmenteCambia() {
        long id = producto(dueno(), "Jabón", "1.00", 1);
        String editor = con(NEGOCIO, "GESTIONAR_PRODUCTOS");

        Map<String, Object> mismoPrecio = datos("Jabón de tocador", "1.00", 1);
        assertThat(http.put("/api/v1/productos/" + id, editor, mismoPrecio).estado()).as("solo el nombre").isEqualTo(200);

        Map<String, Object> otroPrecio = datos("Jabón de tocador", "1.25", 1);
        assertThat(http.put("/api/v1/productos/" + id, editor, otroPrecio).estado()).as("cambiar el precio").isEqualTo(403);
        assertThat(http.put("/api/v1/productos/" + id, editor, datos("Jabón de tocador", "1.00", 2)).estado()).as("cambiar la tarifa").isEqualTo(403);

        Map<String, Object> lotes = datos("Jabón de tocador", "1.00", 1);
        lotes.put("controlaLotes", true);
        assertThat(http.put("/api/v1/productos/" + id, editor, lotes).estado()).as("lotes").isEqualTo(403);

        String conPrecios = con(NEGOCIO, "GESTIONAR_PRODUCTOS", "CAMBIAR_PRECIOS");
        Respuesta cambiado = http.put("/api/v1/productos/" + id, conPrecios, otroPrecio);
        assertThat(cambiado.estado()).isEqualTo(200);
        assertThat(cambiado.cuerpo().get("precioFinal").decimalValue()).isEqualByComparingTo("1.44");
        assertThat(jdbc.sql("SELECT datos->'detalle' FROM evento_salida WHERE datos->>'accion' = 'PRODUCTO_EDITADO' ORDER BY creado_en DESC LIMIT 1").query(String.class).single())
                .contains("precioAnterior").contains("1.25");
        assertThat(http.put("/api/v1/productos/" + id, http.usuario(NEGOCIO, false, java.util.Set.of("VER_STOCK"), java.util.Set.of()), otroPrecio).estado())
                .as("sin permiso de gestionar productos").isEqualTo(403);
    }

    @Test
    void dosEdicionesConLaMismaVersionNoSePisan() {
        long id = producto(dueno(), "Fideos", "1.00", 1);
        Map<String, Object> d = datos("Fideos finos", "1.00", 1);
        d.put("version", 1);
        assertThat(http.put("/api/v1/productos/" + id, dueno(), d).estado()).isEqualTo(200);
        d.put("nombre", "Fideos gruesos");
        Respuesta segunda = http.put("/api/v1/productos/" + id, dueno(), d);
        assertThat(segunda.estado()).isEqualTo(409);
        assertThat(segunda.codigo()).isEqualTo("CONFLICTO");
        assertThat(http.get("/api/v1/productos/" + id, dueno()).cuerpo().get("nombre").asString()).isEqualTo("Fideos finos");
    }

    @Test
    void eliminarEsLogicoYConservaLosCodigosReservados() {
        Map<String, Object> d = datos("Vela", "0.50", 1);
        d.put("codigo", "7861234567890");
        long id = http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();

        assertThat(http.delete("/api/v1/productos/" + id, dueno()).estado()).isEqualTo(204);
        assertThat(http.get("/api/v1/productos/" + id, dueno()).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/productos?q=vela", dueno()).cuerpo().get("total").asLong()).isZero();
        assertThat(http.get("/api/v1/codigos/7861234567890", dueno()).estado()).as("ya no se vende").isEqualTo(404);
        assertThat(jdbc.sql("SELECT eliminado FROM producto WHERE id = :id").param("id", id).query(Boolean.class).single()).as("la fila se conserva").isTrue();

        Respuesta reutilizado = http.post("/api/v1/productos", dueno(), d);
        assertThat(reutilizado.estado()).isEqualTo(409);
        assertThat(reutilizado.codigo()).isEqualTo("CODIGO_DUPLICADO");
        assertThat(http.delete("/api/v1/productos/" + id, dueno()).estado()).as("ya eliminado").isEqualTo(404);
    }

    @Test
    void laPresentacionConvierteALaUnidadBaseYTomaElPrecioDeLaBaseSiNoTienePropio() {
        long id = producto(dueno(), "Arroz", "0.50", 2);
        Respuesta r = http.post("/api/v1/productos/" + id + "/presentaciones", dueno(), Map.of("nombre", "Quintal", "equivalencia", 100));
        assertThat(r.estado()).isEqualTo(201);
        var quintal = r.cuerpo().get("presentaciones").get(0);
        assertThat(quintal.get("equivalencia").decimalValue()).isEqualByComparingTo("100");
        assertThat(quintal.get("precioSinIva").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(quintal.get("precioPropio").asBoolean()).isFalse();
        assertThat(quintal.get("codigoPrincipal").asString()).as("también recibe su código interno").isEqualTo("P000002");

        var item = http.get("/api/v1/codigos/P000002", dueno()).cuerpo();
        assertThat(item.get("cantidadBase").decimalValue()).isEqualByComparingTo("100");
        assertThat(item.get("presentacion").asString()).isEqualTo("Quintal");
        assertThat(item.get("presentacionId").asLong()).isEqualTo(quintal.get("id").asLong());
        var base = http.get("/api/v1/codigos/P000001", dueno()).cuerpo();
        assertThat(base.get("cantidadBase").decimalValue()).isEqualByComparingTo("1");
        assertThat(base.has("presentacionId")).isFalse();
        assertThat(base.get("unidad").asString()).isEqualTo("u");
    }

    @Test
    void elPrecioPropioDeLaPresentacionLoFijaQuienPuedeCambiarPrecios() {
        long id = producto(dueno(), "Gaseosa", "1.00", 1);
        String editor = con(NEGOCIO, "GESTIONAR_PRODUCTOS");
        Map<String, Object> docena = Map.of("nombre", "Caja x12", "equivalencia", 12, "precioSinIva", new BigDecimal("10.50"));

        assertThat(http.post("/api/v1/productos/" + id + "/presentaciones", editor, docena).estado()).isEqualTo(403);
        Respuesta ok = http.post("/api/v1/productos/" + id + "/presentaciones", con(NEGOCIO, "GESTIONAR_PRODUCTOS", "CAMBIAR_PRECIOS"), docena);
        assertThat(ok.estado()).isEqualTo(201);
        var caja = ok.cuerpo().get("presentaciones").get(0);
        assertThat(caja.get("precioPropio").asBoolean()).isTrue();
        assertThat(caja.get("precioFinal").decimalValue()).isEqualByComparingTo("12.08");

        long cajaId = caja.get("id").asLong();
        Respuesta sinCambio = http.put("/api/v1/presentaciones/" + cajaId, editor, Map.of("nombre", "Caja de 12", "equivalencia", 12));
        assertThat(sinCambio.estado()).as("renombrar sin tocar el precio").isEqualTo(200);
        assertThat(http.put("/api/v1/presentaciones/" + cajaId, editor, Map.of("nombre", "Caja de 12", "equivalencia", 12, "precioSinIva", 9)).estado()).isEqualTo(403);
    }

    @Test
    void laPresentacionSeValidaYSePuedeDesactivar() {
        long id = producto(dueno(), "Huevos", "0.20", 2);
        String ruta = "/api/v1/productos/" + id + "/presentaciones";
        assertThat(http.post(ruta, dueno(), Map.of("nombre", "Cubeta", "equivalencia", 0)).estado()).isEqualTo(400);
        assertThat(http.post(ruta, dueno(), Map.of("nombre", "Cubeta")).estado()).isEqualTo(400);
        assertThat(http.post(ruta, dueno(), Map.of("nombre", "Cubeta", "equivalencia", 30, "paraCompra", false, "paraVenta", false)).estado()).as("debe servir para algo").isEqualTo(400);
        long cubeta = http.post(ruta, dueno(), Map.of("nombre", "Cubeta", "equivalencia", 30)).cuerpo().get("presentaciones").get(0).get("id").asLong();
        assertThat(http.post(ruta, dueno(), Map.of("nombre", "cubeta", "equivalencia", 15)).estado()).as("nombre repetido").isEqualTo(409);

        String codigo = http.get("/api/v1/productos/" + id, dueno()).cuerpo().get("presentaciones").get(0).get("codigoPrincipal").asString();
        assertThat(http.get("/api/v1/codigos/" + codigo, dueno()).estado()).isEqualTo(200);
        assertThat(http.post("/api/v1/presentaciones/" + cubeta + "/desactivar", dueno(), null).cuerpo().get("presentaciones").get(0).get("activa").asBoolean()).isFalse();
        assertThat(http.get("/api/v1/codigos/" + codigo, dueno()).estado()).as("una presentación desactivada no se vende").isEqualTo(404);
        http.post("/api/v1/presentaciones/" + cubeta + "/activar", dueno(), null);
        assertThat(http.get("/api/v1/codigos/" + codigo, dueno()).estado()).isEqualTo(200);
    }

    @Test
    void duplicarCopiaLaFichaYLasPresentacionesPeroNoElCostoNiLosCodigos() {
        Map<String, Object> d = datos("Camiseta S roja", "8.00", 1);
        d.put("costo", new BigDecimal("4.00"));
        d.put("codigo", "CAM-S-R");
        d.put("codigosAdicionales", List.of("7000000000001"));
        d.put("controlaLotes", true);
        long origen = http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();
        http.post("/api/v1/productos/" + origen + "/presentaciones", dueno(), Map.of("nombre", "Docena", "equivalencia", 12));

        Respuesta copia = http.post("/api/v1/productos/" + origen + "/duplicar", dueno(), Map.of("nombre", "Camiseta M roja"));
        assertThat(copia.estado()).isEqualTo(201);
        var c = copia.cuerpo();
        assertThat(c.get("nombre").asString()).isEqualTo("Camiseta M roja");
        assertThat(c.get("precioSinIva").decimalValue()).isEqualByComparingTo("8.00");
        assertThat(c.get("controlaLotes").asBoolean()).isTrue();
        assertThat(c.has("costo")).as("el costo no se copia").isFalse();
        assertThat(c.get("presentaciones")).hasSize(1);
        assertThat(c.get("codigos")).hasSize(2);
        assertThat(c.get("codigos").findValuesAsString("codigo")).doesNotContain("CAM-S-R", "7000000000001");
        assertThat(c.get("id").asLong()).isNotEqualTo(origen);
        assertThat(http.post("/api/v1/productos/" + origen + "/duplicar", dueno(), Map.of("nombre", " ")).estado()).isEqualTo(400);
        assertThat(http.post("/api/v1/productos/" + origen + "/duplicar", con(NEGOCIO, "VER_STOCK"), Map.of("nombre", "X")).estado()).isEqualTo(403);
    }

    @Test
    void lasCategoriasYUnidadesPropiasSeCreanYSeDesactivanSinBorrarse() {
        long cat = http.post("/api/v1/categorias", dueno(), Map.of("nombre", "Limpieza")).cuerpo().get("id").asLong();
        assertThat(http.post("/api/v1/categorias", dueno(), Map.of("nombre", "limpieza")).estado()).isEqualTo(409);
        assertThat(http.post("/api/v1/categorias", con(NEGOCIO, "GESTIONAR_PRODUCTOS"), Map.of("nombre", "Otra")).estado()).isEqualTo(403);
        Map<String, Object> d = datos("Detergente", "2.00", 1);
        d.put("categoriaId", cat);
        long id = http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();
        assertThat(http.get("/api/v1/productos/" + id, dueno()).cuerpo().get("categoria").asString()).isEqualTo("Limpieza");
        assertThat(http.get("/api/v1/productos?categoriaId=" + cat, dueno()).cuerpo().get("total").asLong()).isEqualTo(1);

        assertThat(http.post("/api/v1/categorias/" + cat + "/desactivar", dueno(), null).cuerpo().get("activa").asBoolean()).isFalse();
        assertThat(http.get("/api/v1/productos/" + id, dueno()).cuerpo().get("categoria").asString()).as("el producto conserva su categoría").isEqualTo("Limpieza");
        assertThat(http.post("/api/v1/productos", dueno(), d).estado()).as("no se asigna una categoría desactivada").isEqualTo(400);
        assertThat(http.get("/api/v1/categorias?soloActivas=true", dueno()).cuerpo().findValuesAsString("nombre")).doesNotContain("Limpieza");

        Respuesta unidad = http.post("/api/v1/unidades", dueno(), Map.of("nombre", "Quintal", "abreviatura", "qq"));
        assertThat(unidad.estado()).isEqualTo(200);
        assertThat(unidad.cuerpo().get("esComun").asBoolean()).isFalse();
        assertThat(http.post("/api/v1/unidades", dueno(), Map.of("nombre", "Otro", "abreviatura", "KG")).estado()).as("abreviatura repetida").isEqualTo(409);
        assertThat(http.post("/api/v1/unidades/" + unidad.cuerpo().get("id").asLong() + "/desactivar", dueno(), null).cuerpo().get("activa").asBoolean()).isFalse();
        assertThat(http.get("/api/v1/unidades", dueno()).cuerpo()).hasSize(8);
    }
}
