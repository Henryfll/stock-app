package ec.stockapp.identidadacceso.exportacion;

import ec.stockapp.kerneldatos.exportacion.ExportadorCsv;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** La parte de identidad de «Descargar mis datos» (RF-45): equipo, roles y locales asignados. Nunca claves, sesiones ni intentos de ingreso. */
@Service
public class ServicioExportacion {

    static final Map<String, String> ARCHIVOS = new LinkedHashMap<>();

    static {
        ARCHIVOS.put("equipo", """
                SELECT m.id AS membresia_id, c.nombre, c.correo, c.telefono, r.nombre AS rol, r.es_dueno, m.activa
                FROM membresia m JOIN cuenta c ON c.id = m.cuenta_id JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id
                WHERE m.negocio_id = ? ORDER BY m.id
                """);
        ARCHIVOS.put("roles", "SELECT id AS rol_id, nombre, es_dueno, activo FROM rol WHERE negocio_id = ? ORDER BY id");
        ARCHIVOS.put("roles_permisos", "SELECT rol_id, permiso FROM rol_permiso WHERE negocio_id = ? ORDER BY rol_id, permiso");
        ARCHIVOS.put("equipo_locales", "SELECT membresia_id, local_id FROM membresia_local WHERE negocio_id = ? ORDER BY membresia_id, local_id");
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
