package ec.stockapp.identidadacceso.equipo;

import ec.stockapp.identidadacceso.clave.PoliticaClaves;
import ec.stockapp.kernel.permisos.Permiso;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Parte de identidad del alta de un negocio (la orquesta {@code plataforma}): roles base y primer dueño. */
@Service
public class ServicioAlta {

    public record ResultadoAlta(boolean yaExistia, Long cuentaId, String claveTemporal) {
    }

    private final JdbcClient jdbc;
    private final PoliticaClaves politica;
    private final ServicioEquipo equipo;

    public ServicioAlta(JdbcClient jdbc, PoliticaClaves politica, ServicioEquipo equipo) {
        this.jdbc = jdbc;
        this.politica = politica;
        this.equipo = equipo;
    }

    /** Idempotente por negocio: repetir la llamada no crea otra cuenta ni devuelve otra contraseña. */
    @Transactional
    public ResultadoAlta crearNegocioConDueno(long negocioId, String estado, String correo, String nombre, String telefono) {
        jdbc.sql("""
                INSERT INTO negocio_ref (negocio_id, estado, version_objeto) VALUES (:n, :e, 1)
                ON CONFLICT (negocio_id) DO NOTHING
                """).param("n", negocioId).param("e", estado).update();
        Long duenoExistente = jdbc.sql("SELECT id FROM rol WHERE negocio_id = :n AND es_dueno").param("n", negocioId)
                .query(Long.class).optional().orElse(null);
        if (duenoExistente != null) {
            return new ResultadoAlta(true, null, null);
        }
        long rolDueno = jdbc.sql("INSERT INTO rol (negocio_id, nombre, es_dueno) VALUES (:n, 'Dueño', true) RETURNING id")
                .param("n", negocioId).query(Long.class).single();
        long rolVendedor = jdbc.sql("INSERT INTO rol (negocio_id, nombre) VALUES (:n, 'Vendedor') RETURNING id")
                .param("n", negocioId).query(Long.class).single();
        for (Permiso permiso : Permiso.inicialesDelVendedor()) {
            jdbc.sql("INSERT INTO rol_permiso (negocio_id, rol_id, permiso) VALUES (:n, :r, :p)")
                    .param("n", negocioId).param("r", rolVendedor).param("p", permiso.name()).update();
        }
        String temporal = politica.generarTemporal();
        long cuentaId = equipo.insertarCuenta(correo, nombre, telefono, temporal);
        equipo.insertarMembresia(negocioId, cuentaId, rolDueno, Set.of());
        return new ResultadoAlta(false, cuentaId, temporal);
    }
}
