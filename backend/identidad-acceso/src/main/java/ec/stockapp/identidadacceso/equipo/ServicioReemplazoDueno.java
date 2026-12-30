package ec.stockapp.identidadacceso.equipo;

import ec.stockapp.identidadacceso.clave.HashClaves;
import ec.stockapp.identidadacceso.clave.PoliticaClaves;
import ec.stockapp.identidadacceso.eventos.Emisor;
import ec.stockapp.identidadacceso.sesion.ServicioSesiones;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reemplazo de un dueño por soporte (RF-57): el administrador, tras verificar documentos (RF-60), cambia nombre, correo y contraseña temporal
 * de la cuenta del dueño. El anterior pierde el acceso al instante (sesiones cerradas, contraseña distinta), los demás dueños reciben aviso y
 * el correo anterior se entera del cambio. La llamada viene de plataforma con token de servicio; nunca de un usuario.
 */
@Service
public class ServicioReemplazoDueno {

    public record Dueno(long membresiaId, long cuentaId, String nombre, String correo, String telefono, boolean activa) {
    }

    public record Reemplazo(long membresiaId, long cuentaId, String claveTemporal, int diasDeVigencia) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final HashClaves claves;
    private final PoliticaClaves politica;
    private final ServicioSesiones sesiones;
    private final Emisor emisor;

    public ServicioReemplazoDueno(JdbcClient jdbc, Clock reloj, HashClaves claves, PoliticaClaves politica, ServicioSesiones sesiones, Emisor emisor) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.claves = claves;
        this.politica = politica;
        this.sesiones = sesiones;
        this.emisor = emisor;
    }

    @Transactional(readOnly = true)
    public List<Dueno> duenos(long negocioId) {
        return jdbc.sql("""
                SELECT m.id, c.id, c.nombre, c.correo, c.telefono, m.activa FROM membresia m
                JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id AND r.es_dueno JOIN cuenta c ON c.id = m.cuenta_id
                WHERE m.negocio_id = :n ORDER BY m.id
                """).param("n", negocioId).query((rs, i) -> new Dueno(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getBoolean(6))).list();
    }

    @Transactional
    public Reemplazo reemplazar(long adminCuentaId, long negocioId, long membresiaId, String nombre, String correo, String telefono) {
        if (nombre == null || nombre.isBlank() || correo == null || !correo.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") || correo.length() > 200 || nombre.length() > 150) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Escribe el nombre y un correo válido del nuevo dueño.");
        }
        // Se bloquea la membresía: dos reemplazos simultáneos del mismo dueño no se mezclan.
        var actual = jdbc.sql("""
                SELECT c.id, c.correo, c.nombre FROM membresia m JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id AND r.es_dueno
                JOIN cuenta c ON c.id = m.cuenta_id WHERE m.negocio_id = :n AND m.id = :m FOR UPDATE OF m
                """).param("n", negocioId).param("m", membresiaId).query((rs, i) -> new Object[] {rs.getLong(1), rs.getString(2), rs.getString(3)}).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "Ese dueño no existe en el negocio."));
        long cuentaId = (Long) actual[0];
        String correoAnterior = (String) actual[1];
        String temporal = politica.generarTemporal();
        try {
            jdbc.sql("""
                    UPDATE cuenta SET nombre = :nombre, correo = :correo, telefono = :tel, hash_clave = :h, clave_temporal = true, clave_temporal_vence_en = :vence,
                           intentos_fallidos = 0, bloqueada_hasta = NULL, terminos_version = NULL, terminos_aceptados_en = NULL, recorrido_visto = false, activa = true
                    WHERE id = :id
                    """).param("nombre", nombre.trim()).param("correo", correo.trim()).param("tel", telefono == null || telefono.isBlank() ? null : telefono.trim())
                    .param("h", claves.hashear(temporal)).param("vence", Timestamp.from(reloj.instant().plus(ServicioEquipo.VIGENCIA_CLAVE_TEMPORAL))).param("id", cuentaId).update();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CORREO_YA_EXISTE);
        }
        jdbc.sql("UPDATE membresia SET activa = true WHERE negocio_id = :n AND id = :m").param("n", negocioId).param("m", membresiaId).update();
        sesiones.cerrarTodas(cuentaId, Optional.empty());
        // Aviso a los demás dueños, y al correo anterior si cambió (puede ser el de quien perdió el acceso).
        jdbc.sql("""
                SELECT c.correo FROM membresia m JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id AND r.es_dueno
                JOIN cuenta c ON c.id = m.cuenta_id WHERE m.negocio_id = :n AND m.activa AND c.id <> :excepto
                """).param("n", negocioId).param("excepto", cuentaId).query(String.class).list()
                .forEach(c -> emisor.correo(negocioId, "dueno-reemplazado", c, Map.of("cuenta", nombre.trim())));
        if (!correoAnterior.equalsIgnoreCase(correo.trim())) {
            emisor.correo(negocioId, "correo-cambiado", correoAnterior, Map.of("correoNuevo", correo.trim()));
        }
        // Sin contraseñas ni correos completos en el registro: solo identificadores.
        emisor.accionAdmin(adminCuentaId, negocioId, "DUENO_REEMPLAZADO", Map.of("membresiaId", membresiaId, "cuentaId", cuentaId));
        emisor.accion(negocioId, adminCuentaId, "DUENO_REEMPLAZADO_POR_SOPORTE", Map.of("membresiaId", membresiaId));
        return new Reemplazo(membresiaId, cuentaId, temporal, (int) ServicioEquipo.VIGENCIA_CLAVE_TEMPORAL.toDays());
    }
}
