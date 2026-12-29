package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/** Códigos de barras (únicos y no reutilizables), búsqueda y aislamiento entre negocios. */
class CodigosYBusquedaIT extends BaseCatalogoIT {

    private long conCodigo(String token, String nombre, String codigo) {
        Map<String, Object> d = new HashMap<>(Map.of("nombre", nombre, "precioSinIva", new BigDecimal("1.00"), "tarifaIvaId", 1));
        if (codigo != null) {
            d.put("codigo", codigo);
        }
        return http.post("/api/v1/productos", token, d).cuerpo().get("id").asLong();
    }

    @Test
    void unCodigoApuntaAUnSoloItemYNoSeRepiteEnElNegocio() {
        long a = conCodigo(dueno(), "Producto A", "111");
        long b = conCodigo(dueno(), "Producto B", "222");

        Respuesta repetido = http.post("/api/v1/productos/" + b + "/codigos", dueno(), Map.of("codigo", "111"));
        assertThat(repetido.estado()).isEqualTo(409);
        assertThat(repetido.codigo()).isEqualTo("CODIGO_DUPLICADO");
        assertThat(http.post("/api/v1/productos", dueno(), Map.of("nombre", "C", "precioSinIva", 1, "tarifaIvaId", 1, "codigosAdicionales", List.of("333", "111"))).estado())
                .isEqualTo(409);
        assertThat(jdbc.sql("SELECT count(*) FROM codigo_barras WHERE codigo = '333'").query(Long.class).single()).as("la creación falló completa").isZero();
        assertThat(http.get("/api/v1/codigos/111", dueno()).cuerpo().get("productoId").asLong()).isEqualTo(a);
    }

    @Test
    void unProductoTieneUnPrincipalYVariosAdicionalesYElPrincipalSePuedeCambiar() {
        Map<String, Object> d = new HashMap<>(Map.of("nombre", "Atún", "precioSinIva", 1, "tarifaIvaId", 1, "codigo", "AAA", "codigosAdicionales", List.of("BBB")));
        long id = http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();
        Respuesta conTercero = http.post("/api/v1/productos/" + id + "/codigos", dueno(), Map.of("codigo", "CCC"));
        assertThat(conTercero.estado()).isEqualTo(201);
        assertThat(conTercero.cuerpo().get("codigos")).hasSize(3);
        assertThat(conTercero.cuerpo().get("codigoPrincipal").asString()).isEqualTo("AAA");

        long bbb = conTercero.cuerpo().get("codigos").get(1).get("id").asLong();
        Respuesta cambiado = http.post("/api/v1/codigos/" + bbb + "/principal", dueno(), null);
        assertThat(cambiado.cuerpo().get("codigoPrincipal").asString()).isEqualTo("BBB");
        assertThat(cambiado.cuerpo().get("codigos").findValues("principal").stream().filter(n -> n.asBoolean()).count()).isEqualTo(1);
        assertThat(http.post("/api/v1/productos/" + id + "/codigos", dueno(), Map.of("codigo", "DDD", "principal", true)).cuerpo().get("codigoPrincipal").asString()).isEqualTo("DDD");
    }

    @Test
    void elFormatoDelCodigoSeValida() {
        long id = conCodigo(dueno(), "Producto", null);
        assertThat(http.post("/api/v1/productos/" + id + "/codigos", dueno(), Map.of("codigo", "con espacio")).estado()).isEqualTo(400);
        assertThat(http.post("/api/v1/productos/" + id + "/codigos", dueno(), Map.of("codigo", "x".repeat(65))).estado()).isEqualTo(400);
        assertThat(http.post("/api/v1/productos/" + id + "/codigos", dueno(), Map.of("codigo", " ")).estado()).isEqualTo(400);
        assertThat(http.post("/api/v1/productos/" + id + "/codigos", dueno(), Map.of("codigo", "ok", "presentacionId", 999)).estado()).as("presentación ajena").isEqualTo(404);
        assertThat(http.post("/api/v1/productos/999/codigos", dueno(), Map.of("codigo", "ok")).estado()).isEqualTo(404);
    }

    @Test
    void laBaseNoDejaCambiarNiBorrarUnCodigo() {
        conCodigo(dueno(), "Producto", "FIJO");
        assertThat(rechaza("UPDATE codigo_barras SET codigo = 'OTRO' WHERE codigo = 'FIJO'")).isTrue();
        assertThat(rechaza("UPDATE codigo_barras SET producto_id = 999 WHERE codigo = 'FIJO'")).isTrue();
        assertThat(rechaza("DELETE FROM codigo_barras WHERE codigo = 'FIJO'")).isTrue();
        assertThat(rechaza("TRUNCATE codigo_barras")).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM codigo_barras WHERE codigo = 'FIJO'").query(Long.class).single()).isEqualTo(1);
    }

    private boolean rechaza(String sql) {
        try {
            jdbc.sql(sql).update();
            return false;
        } catch (DataAccessException e) {
            return true;
        }
    }

    @Test
    void buscaPorNombreSinTildesNiMayusculasYPorCodigoExactoPrimero() {
        conCodigo(dueno(), "Café Molido 500 g", null);
        conCodigo(dueno(), "Cafetera eléctrica", null);
        conCodigo(dueno(), "Piña en almíbar", null);
        long macana = conCodigo(dueno(), "Nada que ver", "cafe");

        assertThat(nombres("q=cafe")).containsExactly("Nada que ver", "Café Molido 500 g", "Cafetera eléctrica");
        assertThat(nombres("q=cafeter")).containsExactly("Cafetera eléctrica");
        assertThat(nombres("q=pina")).containsExactly("Piña en almíbar");
        assertThat(nombres("q=%25")).as("el comodín no es un comodín").isEmpty();
        assertThat(nombres("q=_a")).isEmpty();
        assertThat(nombres("")).hasSize(4);
        assertThat(macana).isPositive();
    }

    private List<String> nombres(String consulta) {
        return http.get("/api/v1/productos?" + consulta, dueno()).cuerpo().get("items").findValuesAsString("nombre");
    }

    @Test
    void laBusquedaPagina() {
        for (int i = 1; i <= 5; i++) {
            conCodigo(dueno(), "Producto " + i, null);
        }
        var pagina = http.get("/api/v1/productos?pagina=1&tamano=2", dueno()).cuerpo();
        assertThat(pagina.get("total").asLong()).isEqualTo(5);
        assertThat(pagina.get("items").findValuesAsString("nombre")).containsExactly("Producto 3", "Producto 4");
        assertThat(http.get("/api/v1/productos?tamano=100000", dueno()).cuerpo().get("tamano").asInt()).as("el tamaño máximo es 200").isEqualTo(200);
    }

    @Test
    void unCodigoDesconocidoEsNoEncontrado() {
        Respuesta r = http.get("/api/v1/codigos/NOEXISTE", dueno());
        assertThat(r.estado()).isEqualTo(404);
        assertThat(r.codigo()).isEqualTo("NO_ENCONTRADO");
    }

    @Test
    void unNegocioNoVeNiTocaLoDeOtro() {
        Map<String, Object> d = new HashMap<>(Map.of("nombre", "Secreto", "precioSinIva", 1, "tarifaIvaId", 1, "codigo", "COMPARTIDO"));
        long mio = http.post("/api/v1/productos", dueno(), d).cuerpo().get("id").asLong();
        String ajeno = dueno(OTRO);

        assertThat(http.get("/api/v1/productos/" + mio, ajeno).estado()).isEqualTo(404);
        assertThat(http.put("/api/v1/productos/" + mio, ajeno, Map.of("nombre", "Robado", "precioSinIva", 1, "tarifaIvaId", 1)).estado()).isEqualTo(404);
        assertThat(http.delete("/api/v1/productos/" + mio, ajeno).estado()).isEqualTo(404);
        assertThat(http.post("/api/v1/productos/" + mio + "/duplicar", ajeno, Map.of("nombre", "Copia")).estado()).isEqualTo(404);
        assertThat(http.post("/api/v1/productos/" + mio + "/codigos", ajeno, Map.of("codigo", "X")).estado()).isEqualTo(404);
        assertThat(http.post("/api/v1/productos/" + mio + "/presentaciones", ajeno, Map.of("nombre", "P", "equivalencia", 2)).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/codigos/COMPARTIDO", ajeno).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/productos?q=secreto", ajeno).cuerpo().get("total").asLong()).isZero();
        assertThat(http.get("/api/v1/productos?categoriaId=1", ajeno).cuerpo().get("total").asLong()).isZero();
        assertThat(http.get("/api/v1/locales", ajeno).cuerpo().findValuesAsString("nombre")).containsExactly("Otro local");
        assertThat(http.get("/api/v1/categorias", ajeno).cuerpo()).isEmpty();

        // El mismo código puede existir en otro negocio: la unicidad es por negocio.
        d.put("nombre", "Mío también");
        long suyo = http.post("/api/v1/productos", ajeno, d).cuerpo().get("id").asLong();
        assertThat(http.get("/api/v1/codigos/COMPARTIDO", ajeno).cuerpo().get("productoId").asLong()).isEqualTo(suyo);
        assertThat(http.get("/api/v1/codigos/COMPARTIDO", dueno()).cuerpo().get("productoId").asLong()).isEqualTo(mio);
        assertThat(http.get("/api/v1/productos/" + mio, dueno()).cuerpo().get("nombre").asString()).isEqualTo("Secreto");
    }

    @Test
    void elCodigoInternoEsConsecutivoPorNegocio() {
        conCodigo(dueno(), "A", null);
        conCodigo(dueno(), "B", null);
        conCodigo(dueno(OTRO), "C", null);
        assertThat(jdbc.sql("SELECT negocio_id || ':' || codigo FROM codigo_barras ORDER BY negocio_id, codigo").query(String.class).list()).containsExactly("1:P000001", "1:P000002", "2:P000001");
    }

    @Test
    void elCodigoInternoSaltaLosQueYaEstanOcupadosPorUnCodigoManual() {
        conCodigo(dueno(), "Manual", "P000001");
        assertThat(http.post("/api/v1/productos", dueno(), Map.of("nombre", "Auto", "precioSinIva", 1, "tarifaIvaId", 1)).cuerpo().get("codigoPrincipal").asString()).isEqualTo("P000002");
    }

    @Test
    void buscarEntreDosMilProductosTardaMenosDeUnSegundo() {
        jdbc.sql("""
                INSERT INTO producto (negocio_id, nombre, precio_sin_iva, tarifa_iva_id, unidad_id)
                SELECT 1, 'Producto de prueba ' || g || CASE WHEN g % 7 = 0 THEN ' café' ELSE '' END, 1.00, 1, :u FROM generate_series(1, 2000) g
                """).param("u", unidadU(NEGOCIO)).update();
        jdbc.sql("INSERT INTO codigo_barras (negocio_id, codigo, producto_id, principal) SELECT 1, 'C' || id, id, true FROM producto WHERE negocio_id = 1").update();
        jdbc.sql("ANALYZE producto").update();
        String token = dueno();
        http.get("/api/v1/productos?q=cafe", token);

        for (String consulta : List.of("q=cafe", "q=prueba%201999", "q=C1500")) {
            long inicio = System.nanoTime();
            var r = http.get("/api/v1/productos?" + consulta, token);
            long ms = (System.nanoTime() - inicio) / 1_000_000;
            assertThat(r.estado()).isEqualTo(200);
            assertThat(ms).as(consulta + " tardó " + ms + " ms").isLessThan(1000);
        }
        assertThat(http.get("/api/v1/productos?q=C1500", token).cuerpo().get("items").get(0).get("nombre").asString()).isEqualTo("Producto de prueba 1500");
        assertThat(http.get("/api/v1/productos?q=cafe", token).cuerpo().get("total").asLong()).isEqualTo(285);
    }
}
