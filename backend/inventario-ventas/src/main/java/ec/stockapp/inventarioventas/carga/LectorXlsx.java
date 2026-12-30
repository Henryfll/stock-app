package ec.stockapp.inventarioventas.carga;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.xml.parsers.SAXParserFactory;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;

/**
 * Lee la primera hoja de un .xlsx en streaming (SAX), sin armar el libro en memoria. Las fechas salen siempre como
 * {@code aaaa-mm-dd}, sea cual sea el formato de la celda; el resto sale como el texto que el usuario ve.
 */
public final class LectorXlsx {

    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final int MAX_FILAS = 5000;
    public static final int COLUMNAS = 12;

    /** Fila del archivo (número real de la hoja, desde 1) con sus {@value #COLUMNAS} celdas en texto; vacío si no hay dato. */
    public record Fila(int numero, List<String> celdas) {
    }

    static {
        // Contra bombas zip: un .xlsx de 5 MB no puede esconder hojas de cientos de megas (POI ya corta por razón de compresión).
        org.apache.poi.openxml4j.util.ZipSecureFile.setMaxEntrySize(60L * 1024 * 1024);
        org.apache.poi.openxml4j.util.ZipSecureFile.setMinInflateRatio(0.005);
    }

    private LectorXlsx() {
    }

    /** Descarta lo que no sea un .xlsx real mirando los bytes, no el nombre ni el tipo que declara el cliente. */
    public static List<Fila> leer(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El archivo está vacío.");
        }
        if (bytes.length > MAX_BYTES) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El archivo pesa más de 5 MB.");
        }
        if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K' || bytes[2] != 3 || bytes[3] != 4) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El archivo no es un Excel (.xlsx).");
        }
        try (OPCPackage paquete = OPCPackage.open(new ByteArrayInputStream(bytes))) {
            var textos = new ReadOnlySharedStringsTable(paquete);
            var lector = new XSSFReader(paquete);
            StylesTable estilos = lector.getStylesTable();
            Iterator<InputStream> hojas = ((XSSFReader.SheetIterator) lector.getSheetsData());
            if (!hojas.hasNext()) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "El archivo no tiene hojas.");
            }
            var recolector = new Recolector();
            try (InputStream hoja = hojas.next()) {
                SAXParserFactory fabrica = SAXParserFactory.newInstance();
                fabrica.setNamespaceAware(true);
                fabrica.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                XMLReader xml = fabrica.newSAXParser().getXMLReader();
                xml.setContentHandler(new XSSFSheetXMLHandler(estilos, null, textos, recolector, new FormatoFechas(), false));
                xml.parse(new InputSource(hoja));
            }
            return recolector.filas;
        } catch (ErrorNegocio e) {
            throw e;
        } catch (Exception e) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "No se pudo leer el archivo: no es un Excel (.xlsx) válido.");
        }
    }

    private static final class FormatoFechas extends DataFormatter {

        @Override
        public String formatRawCellContents(double valor, int formato, String patron, boolean fecha1904) {
            if (DateUtil.isADateFormat(formato, patron)) {
                return LocalDate.from(DateUtil.getLocalDateTime(valor, fecha1904)).toString();
            }
            return super.formatRawCellContents(valor, formato, patron, fecha1904);
        }
    }

    private static final class Recolector implements XSSFSheetXMLHandler.SheetContentsHandler {

        final List<Fila> filas = new ArrayList<>();
        private List<String> actual;
        private int numero;

        @Override
        public void startRow(int fila) {
            actual = new ArrayList<>(java.util.Collections.nCopies(COLUMNAS, ""));
            numero = fila + 1;
        }

        @Override
        public void endRow(int fila) {
            // La primera fila es el encabezado; las filas totalmente vacías no cuentan.
            if (numero > 1 && actual.stream().anyMatch(c -> !c.isBlank())) {
                if (filas.size() >= MAX_FILAS) {
                    throw new ErrorNegocio(CodigoError.VALIDACION, "El archivo tiene más de " + MAX_FILAS + " filas: divídelo en varios.");
                }
                filas.add(new Fila(numero, actual));
            }
        }

        @Override
        public void cell(String referencia, String valor, XSSFComment comentario) {
            int col = new CellReference(referencia).getCol();
            if (col < COLUMNAS && valor != null) {
                actual.set(col, valor.trim());
            }
        }
    }
}
