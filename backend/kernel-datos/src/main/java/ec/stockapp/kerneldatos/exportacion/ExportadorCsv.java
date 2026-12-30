package ec.stockapp.kerneldatos.exportacion;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DataSourceUtils;

/**
 * Vuelca consultas a CSV (UTF-8 con BOM, coma, comillas RFC 4180) dentro de un ZIP. Cada consulta recibe el negocio como único
 * parámetro (se repite en cada {@code ?}), así que una exportación nunca puede salir de su negocio si la consulta lo filtra.
 * Los textos que empezarían con {@code = + - @} se prefijan con comilla simple para que una hoja de cálculo no los ejecute como fórmula.
 */
public final class ExportadorCsv {

    private final DataSource datos;

    public ExportadorCsv(DataSource datos) {
        this.datos = datos;
    }

    /** {@code archivos}: nombre del archivo CSV (sin extensión) → consulta SQL con {@code ?} para el negocio. En el orden dado. */
    public byte[] comprimir(long negocioId, Map<String, String> archivos) {
        Connection conexion = DataSourceUtils.getConnection(datos);
        try (var salida = new ByteArrayOutputStream(); var zip = new ZipOutputStream(salida, StandardCharsets.UTF_8)) {
            Writer escritor = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
            for (var archivo : archivos.entrySet()) {
                zip.putNextEntry(new ZipEntry(archivo.getKey() + ".csv"));
                escritor.write('\uFEFF');
                volcar(conexion, archivo.getValue(), negocioId, escritor);
                escritor.flush();
                zip.closeEntry();
            }
            zip.finish();
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (SQLException e) {
            throw new IllegalStateException("No se pudo exportar: " + e.getMessage(), e);
        } finally {
            DataSourceUtils.releaseConnection(conexion, datos);
        }
    }

    private static void volcar(Connection c, String sql, long negocioId, Writer w) throws SQLException, IOException {
        try (PreparedStatement st = c.prepareStatement(sql)) {
            int parametros = st.getParameterMetaData().getParameterCount();
            for (int i = 1; i <= parametros; i++) {
                st.setLong(i, negocioId);
            }
            st.setFetchSize(1000);
            try (ResultSet rs = st.executeQuery()) {
                ResultSetMetaData m = rs.getMetaData();
                int columnas = m.getColumnCount();
                boolean[] texto = new boolean[columnas + 1];
                for (int i = 1; i <= columnas; i++) {
                    if (i > 1) {
                        w.write(',');
                    }
                    w.write(celda(m.getColumnLabel(i), false));
                    int tipo = m.getColumnType(i);
                    texto[i] = tipo == Types.VARCHAR || tipo == Types.CHAR || tipo == Types.LONGVARCHAR || tipo == Types.OTHER;
                }
                w.write("\r\n");
                while (rs.next()) {
                    for (int i = 1; i <= columnas; i++) {
                        if (i > 1) {
                            w.write(',');
                        }
                        Object v = rs.getObject(i);
                        w.write(v == null ? "" : celda(v.toString(), texto[i]));
                    }
                    w.write("\r\n");
                }
            }
        }
    }

    static String celda(String valor, boolean protegerFormula) {
        String v = valor;
        if (protegerFormula && !v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        if (v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) {
            return '"' + v.replace("\"", "\"\"") + '"';
        }
        return v;
    }
}
