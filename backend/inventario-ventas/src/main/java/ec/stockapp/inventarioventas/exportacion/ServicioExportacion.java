package ec.stockapp.inventarioventas.exportacion;

import ec.stockapp.kerneldatos.exportacion.ExportadorCsv;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La parte de inventario y ventas de «Descargar mis datos» (RF-45): un CSV por entidad, todo del negocio pedido.
 * Lo llama plataforma con token de servicio; no tiene ruta de usuario. Una sola transacción de solo lectura para que
 * los archivos salgan de la misma foto de la base.
 */
@Service
public class ServicioExportacion {

    /** Archivo → consulta; cada {@code ?} es el negocio. Nada de claves ni de la bandeja de eventos. */
    static final Map<String, String> ARCHIVOS = new LinkedHashMap<>();

    static {
        for (String t : new String[] {"local", "categoria", "unidad", "producto", "presentacion", "codigo_barras", "producto_costo", "lote", "saldo", "stock_minimo", "cliente",
                "documento", "documento_linea", "movimiento_kardex", "venta", "venta_linea", "venta_anulacion", "devolucion", "devolucion_linea", "conteo", "conteo_linea",
                "negocio_config", "stock_inicial"}) {
            ARCHIVOS.put(t, "SELECT * FROM " + t + " WHERE negocio_id = ? ORDER BY 1, 2");
        }
        // negocio_config y producto_costo tienen otra llave primaria: el orden por columnas 1 y 2 sigue siendo determinista.
    }

    private final ExportadorCsv exportador;

    public ServicioExportacion(DataSource datos) {
        this.exportador = new ExportadorCsv(datos);
    }

    @Transactional(readOnly = true)
    public byte[] generar(long negocioId) {
        return exportador.comprimir(negocioId, ARCHIVOS);
    }
}
