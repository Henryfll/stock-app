package ec.stockapp.inventarioventas.carga;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** La plantilla de la carga inicial (BE-50): una hoja de datos con un ejemplo y una hoja de ayuda con los valores válidos del negocio. */
public final class PlantillaXlsx {

    public static final List<String> ENCABEZADOS = List.of("Nombre*", "Precio sin IVA*", "Tarifa de IVA", "Costo", "Código principal*", "Códigos adicionales (separados por coma)",
            "Categoría", "Unidad", "Local", "Cantidad", "Lote", "Fecha de caducidad (aaaa-mm-dd)");

    private PlantillaXlsx() {
    }

    public static byte[] generar(List<String> tarifas, List<String> unidades, List<String> locales, List<String> categorias) {
        try (var libro = new XSSFWorkbook(); var salida = new ByteArrayOutputStream()) {
            var datos = libro.createSheet("Productos");
            Font negrita = libro.createFont();
            negrita.setBold(true);
            CellStyle estilo = libro.createCellStyle();
            estilo.setFont(negrita);
            Row cabecera = datos.createRow(0);
            for (int i = 0; i < ENCABEZADOS.size(); i++) {
                var celda = cabecera.createCell(i);
                celda.setCellValue(ENCABEZADOS.get(i));
                celda.setCellStyle(estilo);
                datos.setColumnWidth(i, 6000);
            }
            Row ejemplo = datos.createRow(1);
            String[] valores = {"Arroz 1 kg", "1.25", tarifas.isEmpty() ? "" : tarifas.get(0), "0.90", "7861234567890", "ARROZ-1KG", categorias.isEmpty() ? "Abarrotes" : categorias.get(0),
                    unidades.isEmpty() ? "" : unidades.get(0), locales.isEmpty() ? "" : locales.get(0), "50", "", ""};
            for (int i = 0; i < valores.length; i++) {
                ejemplo.createCell(i).setCellValue(valores[i]);
            }
            var ayuda = libro.createSheet("Ayuda");
            String[][] reglas = {
                {"Qué es", "Una fila por producto y local. Para varios locales o lotes, repite el código principal en otra fila."},
                {"Obligatorios", "Nombre, precio sin IVA y código principal (para un producto que ya existe basta el código)."},
                {"Cantidad", "En la unidad base del producto. Si la dejas vacía, solo se crea el producto. Las presentaciones se definen en la app."},
                {"Lote y caducidad", "Solo para productos que controlan lotes. Sin lote se usa «INICIAL»."},
                {"Subir dos veces", "No duplica productos ni stock: lo que ya tiene stock inicial en ese local y lote se marca «ya cargado»."},
                {"Categoría nueva", "Si no existe, se crea sola y se avisa en el resultado."},
            };
            int fila = 0;
            for (String[] r : reglas) {
                Row x = ayuda.createRow(fila++);
                x.createCell(0).setCellValue(r[0]);
                x.createCell(1).setCellValue(r[1]);
            }
            fila++;
            fila = lista(ayuda, fila, "Tarifas de IVA válidas", tarifas);
            fila = lista(ayuda, fila, "Unidades válidas", unidades);
            fila = lista(ayuda, fila, "Locales", locales);
            lista(ayuda, fila, "Categorías existentes", categorias);
            ayuda.setColumnWidth(0, 7000);
            ayuda.setColumnWidth(1, 20000);
            libro.write(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int lista(org.apache.poi.ss.usermodel.Sheet hoja, int fila, String titulo, List<String> valores) {
        hoja.createRow(fila++).createCell(0).setCellValue(titulo);
        for (String v : valores) {
            hoja.createRow(fila++).createCell(1).setCellValue(v);
        }
        return fila + 1;
    }
}
