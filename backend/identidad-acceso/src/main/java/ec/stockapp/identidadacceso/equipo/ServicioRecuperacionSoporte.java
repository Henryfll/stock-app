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
 * Recuperación de acceso por soporte (RF-47, RF-60): tras verificar la identidad, el administrador asigna una contraseña temporal a un
 * miembro del negocio (empleado o dueño) y, si hace falta, le cambia el correo. Cierra sus sesiones y avisa; la llamada viene de plataforma.
 */
@Service
public class ServicioRecuperacionSoporte {

    public record Miembro(long membresiaId, long cuentaId, String nombre, String correo, String rol, boolean esDueno, boolean activa) {
    }

    public record Recuperacion(long membresiaId, long cuentaId, String claveTemporal, int diasDeVigencia, boolean correoCambiado) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final HashClaves claves;
    private final PoliticaClaves politica;
    private final ServicioSesiones sesiones;
    private final Emisor emisor;

    public ServicioRecuperacionSoporte(JdbcClient jdbc, Clock reloj, HashClaves claves, PoliticaClaves politica, ServicioSesiones sesiones, Emisor emisor) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.claves = claves;
        this.politica = politica;
        this.sesiones = sesiones;
        this.emisor = emisor;
    }

    @Transactional(readOnly = true)
    public List<Miembro> miembros(long negocioId) {
        return jdbc.sql("""
                SELECT m.id, c.id, c.nombre, c.correo, r.nombre, r.es_dueno, m.activa FROM membresia m
                JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id JOIN cuenta c ON c.id = m.cuenta_id
                WHERE m.negocio_id = :n ORDER BY r.es_dueno DESC, c.nombre
                """).param("n", negocioId).query((rs, i) -> new Miembro(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getBoolean(7))).list();
    }

    @Transactional
    public Recuperacion recuperar(long adminCuentaId, long negocioId, long membresiaId, String correoNuevo) {
        if (correoNuevo != null && !correoNuevo.isBlank() && (!correoNuevo.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") || correoNuevo.length() > 200)) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El correo nuevo no es válido.");
        }
        var m = jdbc.sql("""
                SELECT c.id, c.correo, c.nombre, r.es_dueno FROM membresia m JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id
                JOIN cuenta c ON c.id = m.cuenta_id WHERE m.negocio_id = :n AND m.id = :m FOR UPDATE OF m
                """).param("n", negocioId).param("m", membresiaId)
                .query((rs, i) -> new Object[] {rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)}).optional()
                .orElseThrow(() -> new ErrorNegocio(CodigoError.NO_ENCONTRADO, "Esa persona no pertenece al negocio."));
        long cuentaId = (Long) m[0];
        String correoAnterior = (String) m[1];
        boolean esDueno = (Boolean) m[3];
        boolean cambiaCorreo = correoNuevo != null && !correoNuevo.isBlank() && !correoNuevo.trim().equalsIgnoreCase(correoAnterior);
        String temporal = politica.generarTemporal();
        try {
            jdbc.sql("""
                    UPDATE cuenta SET hash_clave = :h, clave_temporal = true, clave_temporal_vence_en = :vence, intentos_fallidos = 0, bloqueada_hasta = NULL,
                           correo = CASE WHEN :cambia THEN :correo ELSE correo END WHERE id = :id
                    """).param("h", claves.hashear(temporal)).param("vence", Timestamp.from(reloj.instant().plus(ServicioEquipo.VIGENCIA_CLAVE_TEMPORAL)))
                    .param("cambia", cambiaCorreo).param("correo", cambiaCorreo ? correoNuevo.trim() : correoAnterior).param("id", cuentaId).update();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CORREO_YA_EXISTE);
        }
        sesiones.cerrarTodas(cuentaId, Optional.empty());
        if (cambiaCorreo) {
            emisor.correo(negocioId, "correo-cambiado", correoAnterior, Map.of("correoNuevo", correoNuevo.trim()));
        }
        if (esDueno) {
            jdbc.sql("""
                    SELECT c.correo FROM membresia x JOIN rol r ON r.negocio_id = x.negocio_id AND r.id = x.rol_id AND r.es_dueno
                    JOIN cuenta c ON c.id = x.cuenta_id WHERE x.negocio_id = :n AND x.activa AND c.id <> :c
                    """).param("n", negocioId).param("c", cuentaId).query(String.class).list()
                    .forEach(c -> emisor.correo(negocioId, "acceso-recuperado-soporte", c, Map.of("cuenta", (String) m[2])));
        }
        emisor.accionAdmin(adminCuentaId, negocioId, "ACCESO_RECUPERADO", Map.of("membresiaId", membresiaId, "cuentaId", cuentaId, "correoCambiado", cambiaCorreo));
        emisor.accion(negocioId, adminCuentaId, "ACCESO_RECUPERADO_POR_SOPORTE", Map.of("membresiaId", membresiaId));
        return new Recuperacion(membresiaId, cuentaId, temporal, (int) ServicioEquipo.VIGENCIA_CLAVE_TEMPORAL.toDays(), cambiaCorreo);
    }
}
