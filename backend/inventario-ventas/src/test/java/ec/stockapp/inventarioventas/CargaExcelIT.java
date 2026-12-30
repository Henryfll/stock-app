package ec.stockapp.inventarioventas;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.inventarioventas.soporte.Cliente.Respuesta;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Carga inicial con Excel: validar sin guardar, confirmar una sola vez y no duplicar nunca. */
class CargaExcelIT extends BaseCatalogoIT {

    /** Cada fila son hasta 12 textos en el orden de la plantilla; se escriben como texto, salvo {@code Double} y {@code java.time.LocalDate}. */
    static byte[] excel(Object[]... filas) throws Exception {
        try (var libro = new XSSFWorkbook(); var salida = new ByteArrayOutputStream()) {
            var hoja = libro.createSheet("Productos");
            var cabecera = hoja.createRow(0);
            for (int i = 0; i < 12; i++) {
                cabecera.createCell(i).setCellValue("col" + i);
            }
            int r = 1;
            for (Object[] fila : filas) {
                var x = hoja.createRow(r++);
                for (int i = 0; i < fila.length; i++) {
                    Object v = fila[i];
                    if (v == null) {
                        continue;
                    }
                    var c = x.createCell(i);
                    if (v instanceof Double d) {
                        c.setCellValue(d);
                    } else if (v instanceof java.time.LocalDate f) {
                        var estilo = libro.createCellStyle();
                        estilo.setDataFormat(libro.createDataFormat().getFormat("dd/mm/yyyy"));
                        c.setCellValue(f);
                        c.setCellStyle(estilo);
                    } else {
                        c.setCellValue(v.toString());
                    }
                }
            }
            libro.write(salida);
            return salida.toByteArray();
        }
    }

    // nombre, precio, tarifa, costo, código, adicionales, categoría, unidad, local, cantidad, lote, caducidad
    static Object[] f(Object... c) {
        return c;
    }

    private Respuesta validar(byte[] bytes) {
        return http.subir("/api/v1/cargas", dueno(), "carga.xlsx", bytes);
    }

    private String local() {
        return jdbc.sql("SELECT nombre FROM local WHERE negocio_id = 1 ORDER BY id LIMIT 1").query(String.class).single();
    }

    @Test
    void laPlantillaSeDescargaYTraeLosValoresDelNegocio() throws Exception {
        var r = http.descargar("/api/v1/cargas/plantilla", dueno());
        assertThat(r.estado()).isEqualTo(200);
        assertThat(r.tipo()).contains("spreadsheetml");
        try (var libro = new XSSFWorkbook(new ByteArrayInputStream(r.bytes()))) {
            assertThat(libro.getSheet("Productos").getRow(0).getCell(4).getStringCellValue()).startsWith("Código principal");
            var ayuda = libro.getSheet("Ayuda");
            List<String> textos = new java.util.ArrayList<>();
            ayuda.forEach(row -> row.forEach(c -> {
                if (c.getCellType() == CellType.STRING) {
                    textos.add(c.getStringCellValue());
                }
            }));
            assertThat(textos).contains("IVA 15 %", "Local principal", "Bebidas", "Unidad");
        }
        assertThat(http.descargar("/api/v1/cargas/plantilla", con(NEGOCIO, "VER_STOCK")).estado()).isEqualTo(403);
    }

    @Test
    void validarMuestraElResultadoPorFilaSinGuardarProductosNiStock() throws Exception {
        var r = validar(excel(
                f("Arroz 1 kg", "1.25", "IVA 15 %", "0.90", "ARROZ1", "ARROZ-ALT, 7861", "Granos", "Unidad", local(), "50"),
                f("Sal", "0.80", "IVA 0 %", "", "SAL1", "", "Bebidas", "", "", "")));
        assertThat(r.estado()).isEqualTo(201);
        var c = r.cuerpo();
        assertThat(c.get("estado").asString()).isEqualTo("VALIDADA");
        assertThat(c.get("productosNuevos").asInt()).isEqualTo(2);
        assertThat(c.get("stockPorCargar").asInt()).isEqualTo(1);
        assertThat(c.get("categoriasNuevas").findValuesAsString("")).isEmpty();
        assertThat(c.get("categoriasNuevas").get(0).asString()).isEqualTo("Granos");
        assertThat(c.get("resultado").get(0).get("fila").asInt()).as("número de fila de la hoja").isEqualTo(2);
        assertThat(c.get("resultado").get(0).get("stock").asString()).isEqualTo("CARGAR");
        assertThat(jdbc.sql("SELECT count(*) FROM producto").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM categoria WHERE nombre = 'Granos'").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM documento").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT estado FROM carga_excel").query(String.class).single()).isEqualTo("VALIDADA");
    }

    @Test
    void confirmarCreaProductosCategoriasYStockInicialEnElKardex() throws Exception {
        var v = validar(excel(
                f("Arroz 1 kg", "1.25", "IVA 15 %", "0.90", "ARROZ1", "ARROZ-ALT, 7861", "Granos", "Unidad", local(), "50"),
                f("Sal", "0,80", "IVA 0 %", "", "SAL1", "", "Bebidas", "", local(), "10.5"))).cuerpo();
        Respuesta r = http.post("/api/v1/cargas/" + v.get("id").asLong() + "/confirmar", dueno(), null);
        assertThat(r.estado()).isEqualTo(200);
        assertThat(r.cuerpo().get("estado").asString()).isEqualTo("CONFIRMADA");
        assertThat(r.cuerpo().get("resultado").get(0).get("stock").asString()).isEqualTo("CARGADO");

        long arroz = jdbc.sql("SELECT producto_id FROM codigo_barras WHERE codigo = 'ARROZ1'").query(Long.class).single();
        assertThat(saldo(arroz, local1())).isEqualByComparingTo("50");
        assertThat(promedio(arroz)).as("el costo de la fila es el costo de la entrada").isEqualByComparingTo("0.90");
        var producto = http.get("/api/v1/productos/" + arroz, dueno()).cuerpo();
        assertThat(producto.get("precioSinIva").decimalValue()).isEqualByComparingTo("1.25");
        assertThat(producto.get("codigoPrincipal").asString()).isEqualTo("ARROZ1");
        assertThat(http.get("/api/v1/codigos/ARROZ-ALT", dueno()).estado()).as("el código adicional resuelve al producto").isEqualTo(200);
        assertThat(jdbc.sql("SELECT count(*) FROM categoria WHERE nombre = 'Granos'").query(Long.class).single()).isEqualTo(1);
        var kardex = http.get("/api/v1/kardex?productoId=" + arroz, dueno()).cuerpo().get("items");
        assertThat(kardex).hasSize(1);
        assertThat(kardex.get(0).get("motivo").asString()).isEqualTo("Stock inicial");
        assertThat(jdbc.sql("SELECT count(*) FROM stock_inicial").query(Long.class).single()).isEqualTo(2);
        cuadra();
    }

    @Test
    void subirElMismoArchivoDosVecesNoDuplicaProductosNiStock() throws Exception {
        byte[] archivo = excel(f("Arroz", "1.25", "IVA 15 %", "0.90", "ARROZ1", "", "", "", local(), "50"));
        var primera = validar(archivo).cuerpo();
        http.post("/api/v1/cargas/" + primera.get("id").asLong() + "/confirmar", dueno(), null);

        var segunda = validar(archivo).cuerpo();
        assertThat(segunda.get("productosNuevos").asInt()).isZero();
        assertThat(segunda.get("productosExistentes").asInt()).isEqualTo(1);
        assertThat(segunda.get("yaCargados").asInt()).isEqualTo(1);
        assertThat(segunda.get("resultado").get(0).get("stock").asString()).isEqualTo("YA_CARGADO");
        assertThat(http.post("/api/v1/cargas/" + segunda.get("id").asLong() + "/confirmar", dueno(), null).estado()).isEqualTo(200);
        assertThat(jdbc.sql("SELECT count(*) FROM producto").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT sum(cantidad) FROM saldo").query(BigDecimal.class).single()).isEqualByComparingTo("50");
        assertThat(jdbc.sql("SELECT count(*) FROM movimiento_kardex").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void conStockInicialYaCargadoLaCantidadDistintaSeIgnora() throws Exception {
        var a = validar(excel(f("Arroz", "1.25", "IVA 15 %", "", "ARROZ1", "", "", "", local(), "50"))).cuerpo();
        http.post("/api/v1/cargas/" + a.get("id").asLong() + "/confirmar", dueno(), null);
        var b = validar(excel(f("", "", "", "", "ARROZ1", "", "", "", local(), "999"))).cuerpo();
        assertThat(b.get("resultado").get(0).get("stock").asString()).isEqualTo("YA_CARGADO");
        http.post("/api/v1/cargas/" + b.get("id").asLong() + "/confirmar", dueno(), null);
        assertThat(jdbc.sql("SELECT sum(cantidad) FROM saldo").query(BigDecimal.class).single()).isEqualByComparingTo("50");
    }

    @Test
    void unArchivoConErroresMuestraCadaFilaYNoSePuedeConfirmar() throws Exception {
        var r = validar(excel(
                f("Sin código", "1", "IVA 15 %", "", "", "", "", "", "", ""),
                f("", "1", "IVA 15 %", "", "NUEVO1", "", "", "", "", ""),
                f("Sin precio", "", "IVA 15 %", "", "NUEVO2", "", "", "", "", ""),
                f("Tarifa mala", "1", "IVA 99 %", "", "NUEVO3", "", "", "", "", ""),
                f("Precio texto", "mucho", "IVA 15 %", "", "NUEVO4", "", "", "", "", ""),
                f("Decimales", "1.234", "IVA 15 %", "", "NUEVO5", "", "", "", "", ""),
                f("Unidad mala", "1", "IVA 15 %", "", "NUEVO6", "", "", "xyz", "", ""),
                f("Local malo", "1", "IVA 15 %", "", "NUEVO7", "", "", "", "No existe", "5"),
                f("Cantidad negativa", "1", "IVA 15 %", "", "NUEVO8", "", "", "", local(), "-1"),
                f("Cantidad texto", "1", "IVA 15 %", "", "NUEVO9", "", "", "", local(), "diez"),
                f("Con espacio", "1", "IVA 15 %", "", "CON ESPACIO", "", "", "", "", ""),
                f("Buena", "1", "IVA 15 %", "", "BUENA", "", "", "", "", ""))).cuerpo();
        assertThat(r.get("estado").asString()).isEqualTo("CON_ERRORES");
        assertThat(r.get("filasConError").asInt()).isEqualTo(11);
        var filas = r.get("resultado");
        assertThat(filas.get(0).get("errores").get(0).asString()).contains("código principal");
        assertThat(filas.get(1).get("errores").get(0).asString()).contains("nombre");
        assertThat(filas.get(2).get("errores").get(0).asString()).contains("precio");
        assertThat(filas.get(3).get("errores").get(0).asString()).contains("IVA 99 %");
        assertThat(filas.get(5).get("errores").get(0).asString()).contains("2 decimales");
        assertThat(filas.get(11).get("producto").asString()).isEqualTo("NUEVO");
        assertThat(http.post("/api/v1/cargas/" + r.get("id").asLong() + "/confirmar", dueno(), null).estado()).isEqualTo(409);
        assertThat(jdbc.sql("SELECT count(*) FROM producto").query(Long.class).single()).isZero();
    }

    @Test
    void elMismoCodigoEnVariosLocalesYLotesCargaCadaUnoUnaVez() throws Exception {
        long segundo = local2();
        String nombre2 = jdbc.sql("SELECT nombre FROM local WHERE id = :id").param("id", segundo).query(String.class).single();
        var v = validar(excel(
                f("Aceite", "3", "IVA 15 %", "2", "ACE1", "", "", "", local(), "10"),
                f("", "", "", "", "ACE1", "", "", "", nombre2, "4"),
                f("", "", "", "", "ACE1", "", "", "", local(), "9"))).cuerpo();
        assertThat(v.get("filasConError").asInt()).isEqualTo(1);
        assertThat(v.get("resultado").get(2).get("errores").get(0).asString()).contains("ya aparece");
        var ok = validar(excel(
                f("Aceite", "3", "IVA 15 %", "2", "ACE1", "", "", "", local(), "10"),
                f("", "", "", "", "ACE1", "", "", "", nombre2, "4"))).cuerpo();
        http.post("/api/v1/cargas/" + ok.get("id").asLong() + "/confirmar", dueno(), null);
        long p = jdbc.sql("SELECT id FROM producto").query(Long.class).single();
        assertThat(saldo(p, local1())).isEqualByComparingTo("10");
        assertThat(saldo(p, segundo)).isEqualByComparingTo("4");
        assertThat(jdbc.sql("SELECT count(*) FROM documento").query(Long.class).single()).as("un documento por local").isEqualTo(2);
        cuadra();
    }

    @Test
    void conLotesLaCaducidadYElLoteInicialSeRespetanYSeIgnoranDondeNoAplican() throws Exception {
        jdbc.sql("UPDATE negocio_config SET controla_lotes_inicial = true WHERE negocio_id = 1").update();
        var v = validar(excel(
                f("Yogur", "1", "IVA 15 %", "0.5", "YOG1", "", "", "", local(), "10", "L1", "2030-05-20"),
                f("", "", "", "", "YOG1", "", "", "", local(), "5", "", java.time.LocalDate.of(2030, 6, 1)),
                f("Leche", "1", "IVA 15 %", "0.5", "LEC1", "", "", "", local(), "3", "", "2030-01-15"))).cuerpo();
        assertThat(v.get("filasConError").asInt()).isZero();
        http.post("/api/v1/cargas/" + v.get("id").asLong() + "/confirmar", dueno(), null);
        var lotes = jdbc.sql("SELECT l.codigo || ':' || coalesce(l.caducidad::text, '-') || ':' || s.cantidad FROM saldo s JOIN lote l ON l.id = s.lote_id JOIN producto p ON p.id = s.producto_id WHERE p.nombre = 'Yogur' ORDER BY l.codigo")
                .query(String.class).list();
        assertThat(lotes).containsExactly("INICIAL:2030-06-01:5.00", "L1:2030-05-20:10.00");
        cuadra();
        // Un producto que no controla lotes ignora lote y caducidad con un aviso.
        jdbc.sql("UPDATE negocio_config SET controla_lotes_inicial = false WHERE negocio_id = 1").update();
        var sin = validar(excel(f("Tuerca", "1", "IVA 15 %", "", "TUE1", "", "", "", local(), "3", "X", "2030-01-01"))).cuerpo();
        assertThat(sin.get("filasConError").asInt()).isZero();
        assertThat(sin.get("resultado").get(0).get("avisos").get(0).asString()).contains("no controla lotes");
    }

    @Test
    void sinPermisoDeCostosLaColumnaDeCostoSeIgnora() throws Exception {
        String sinCostos = http.usuario(NEGOCIO, true, Set.of("CARGA_INICIAL_EXCEL", "GESTIONAR_PRODUCTOS", "VER_STOCK"), Set.of());
        var v = http.subir("/api/v1/cargas", sinCostos, "c.xlsx", excel(f("Caro", "5", "IVA 15 %", "3.00", "CARO1", "", "", "", local(), "4"))).cuerpo();
        assertThat(v.get("resultado").get(0).get("avisos").get(0).asString()).contains("costos");
        assertThat(http.post("/api/v1/cargas/" + v.get("id").asLong() + "/confirmar", sinCostos, null).estado()).isEqualTo(200);
        long p = jdbc.sql("SELECT id FROM producto").query(Long.class).single();
        assertThat(promedio(p)).isNull();
        assertThat(jdbc.sql("SELECT costo FROM producto").query(BigDecimal.class).optional()).isEmpty();
        assertThat(jdbc.sql("SELECT costo_pendiente FROM movimiento_kardex").query(Boolean.class).single()).as("queda pendiente de costo").isTrue();
    }

    @Test
    void laTarifaEnBlancoTomaLaHabitualDelNegocio() throws Exception {
        producto(dueno(), "Existente", "1.00", 3);
        producto(dueno(), "Otro", "1.00", 3);
        var v = validar(excel(f("Nuevo", "2", "", "", "NUE1", "", "", "", "", ""))).cuerpo();
        http.post("/api/v1/cargas/" + v.get("id").asLong() + "/confirmar", dueno(), null);
        assertThat(jdbc.sql("SELECT tarifa_iva_id FROM producto WHERE nombre = 'Nuevo'").query(Long.class).single()).as("la más usada: IVA 12 %").isEqualTo(3);
    }

    @Test
    void rechazaArchivosQueNoSonExcelYRespetaPermisosYNegocios() throws Exception {
        assertThat(http.subir("/api/v1/cargas", dueno(), "falso.xlsx", "esto no es un excel".getBytes()).estado()).isEqualTo(400);
        assertThat(http.subir("/api/v1/cargas", dueno(), "vacio.xlsx", new byte[0]).estado()).isEqualTo(400);
        byte[] zipFalso = new byte[] {'P', 'K', 3, 4, 1, 2, 3, 4, 5, 6, 7, 8};
        assertThat(http.subir("/api/v1/cargas", dueno(), "zip.xlsx", zipFalso).estado()).isEqualTo(400);
        assertThat(http.subir("/api/v1/cargas", dueno(), "vacia.xlsx", excel()).estado()).as("sin filas de datos").isEqualTo(400);

        byte[] bueno = excel(f("Privado", "1", "IVA 15 %", "", "PRIV1", "", "", "", local(), "1"));
        assertThat(http.subir("/api/v1/cargas", con(NEGOCIO, "VER_STOCK"), "c.xlsx", bueno).estado()).isEqualTo(403);
        long id = validar(bueno).cuerpo().get("id").asLong();
        assertThat(http.get("/api/v1/cargas/" + id, dueno(OTRO)).estado()).isEqualTo(404);
        assertThat(http.post("/api/v1/cargas/" + id + "/confirmar", dueno(OTRO), null).estado()).isEqualTo(404);
        assertThat(http.get("/api/v1/cargas", dueno(OTRO)).cuerpo()).isEmpty();
        assertThat(http.get("/api/v1/cargas", dueno()).cuerpo()).hasSize(1);
    }

    @Test
    void unEmpleadoSoloCargaStockEnSusLocales() throws Exception {
        long otro = local2();
        String nombreOtro = jdbc.sql("SELECT nombre FROM local WHERE id = :id").param("id", otro).query(String.class).single();
        String empleado = http.usuarioDeCuenta(800, NEGOCIO, false, Set.of("CARGA_INICIAL_EXCEL"), Set.of(local1()));
        var v = http.subir("/api/v1/cargas", empleado, "c.xlsx", excel(f("Ajeno", "1", "IVA 15 %", "", "AJ1", "", "", "", nombreOtro, "5"))).cuerpo();
        assertThat(v.get("estado").asString()).isEqualTo("CON_ERRORES");
        assertThat(v.get("resultado").get(0).get("errores").get(0).asString()).contains("No tienes asignado");
    }

    @Test
    void dosConfirmacionesSimultaneasAplicanUnaSolaVez() throws Exception {
        var v = validar(excel(f("Carrera", "1", "IVA 15 %", "1", "CAR1", "", "", "", local(), "20"))).cuerpo();
        long id = v.get("id").asLong();
        String token = dueno();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        List<java.util.concurrent.Callable<Respuesta>> tareas = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            tareas.add(() -> http.post("/api/v1/cargas/" + id + "/confirmar", token, null));
        }
        for (var f : pool.invokeAll(tareas)) {
            assertThat(f.get().estado()).isEqualTo(200);
        }
        pool.shutdown();
        assertThat(jdbc.sql("SELECT sum(cantidad) FROM saldo").query(BigDecimal.class).single()).isEqualByComparingTo("20");
        assertThat(jdbc.sql("SELECT count(*) FROM producto").query(Long.class).single()).isEqualTo(1);
        cuadra();
    }

    @Test
    void unaBombaZipSeRechazaSinAgotarLaMemoria() throws Exception {
        var salida = new ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(salida)) {
            String[][] partes = {
                {"[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>"},
                {"_rels/.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"},
                {"xl/workbook.xml", "<?xml version=\"1.0\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Productos\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"},
                {"xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>"},
            };
            for (String[] p : partes) {
                zip.putNextEntry(new java.util.zip.ZipEntry(p[0]));
                zip.write(p[1].getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.putNextEntry(new java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"));
            zip.write("<?xml version=\"1.0\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData><row r=\"2\"><c r=\"A2\" t=\"inlineStr\"><is><t>".getBytes());
            byte[] bloque = new byte[1024 * 1024];
            java.util.Arrays.fill(bloque, (byte) 'a');
            for (int i = 0; i < 200; i++) {
                zip.write(bloque);
            }
            zip.write("</t></is></c></row></sheetData></worksheet>".getBytes());
            zip.closeEntry();
        }
        assertThat(salida.size()).as("el archivo comprimido es pequeño").isLessThan(5 * 1024 * 1024);
        assertThat(http.subir("/api/v1/cargas", dueno(), "bomba.xlsx", salida.toByteArray()).estado()).isEqualTo(400);
    }

    @Test
    void hayUnTopeDeArchivosPorHora() throws Exception {
        byte[] bueno = excel(f("Uno", "1", "IVA 15 %", "", "TOPE1", "", "", "", "", ""));
        for (int i = 0; i < ServicioCargaExcelTope.MAX; i++) {
            assertThat(validar(bueno).estado()).isEqualTo(201);
        }
        assertThat(validar(bueno).estado()).isEqualTo(429);
        assertThat(http.subir("/api/v1/cargas", dueno(OTRO), "c.xlsx", bueno).estado()).as("otro negocio no se afecta").isEqualTo(201);
    }

    @Autowired ec.stockapp.inventarioventas.carga.ServicioCargaExcel cargas;

    @Test
    void laPurgaBorraLasCargasViejasSinConfirmarYConservaLasConfirmadas() throws Exception {
        long sinConfirmar = validar(excel(f("A", "1", "IVA 15 %", "", "PUR1", "", "", "", "", ""))).cuerpo().get("id").asLong();
        long confirmada = validar(excel(f("B", "1", "IVA 15 %", "", "PUR2", "", "", "", local(), "1"))).cuerpo().get("id").asLong();
        http.post("/api/v1/cargas/" + confirmada + "/confirmar", dueno(), null);
        long reciente = validar(excel(f("C", "1", "IVA 15 %", "", "PUR3", "", "", "", "", ""))).cuerpo().get("id").asLong();
        jdbc.sql("UPDATE carga_excel SET creado_en = now() - interval '31 days' WHERE id IN (:a, :b)").param("a", sinConfirmar).param("b", confirmada).update();
        assertThat(cargas.purgar()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT id FROM carga_excel ORDER BY id").query(Long.class).list()).containsExactly(confirmada, reciente);
    }

    private interface ServicioCargaExcelTope {
        int MAX = 30;
    }
}
