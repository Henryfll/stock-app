package ec.stockapp.identidadacceso.equipo;

import ec.stockapp.identidadacceso.clave.HashClaves;
import ec.stockapp.identidadacceso.clave.PoliticaClaves;
import ec.stockapp.identidadacceso.eventos.Emisor;
import ec.stockapp.identidadacceso.sesion.ServicioSesiones;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import ec.stockapp.kernel.seguridad.ContextoActual;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Equipo, roles y dueños de un negocio (RF-03 a 12). Toda operación toma el negocio del contexto de la petición,
 * nunca de los parámetros, y todas las consultas filtran por {@code negocio_id}.
 */
@Service
public class ServicioEquipo {

    public static final Duration VIGENCIA_CLAVE_TEMPORAL = Duration.ofDays(7);

    public record EmpleadoCreado(long membresiaId, long cuentaId, String claveTemporal) {
    }

    public record MiembroEquipo(long membresiaId, long cuentaId, String nombre, String correo, String telefono,
            long rolId, String rol, boolean esDueno, boolean activa, List<Long> locales) {
    }

    public record RolVista(long id, String nombre, boolean esDueno, boolean activo, Set<String> permisos) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final HashClaves claves;
    private final PoliticaClaves politica;
    private final ServicioSesiones sesiones;
    private final Emisor emisor;

    public ServicioEquipo(JdbcClient jdbc, Clock reloj, HashClaves claves, PoliticaClaves politica,
            ServicioSesiones sesiones, Emisor emisor) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.claves = claves;
        this.politica = politica;
        this.sesiones = sesiones;
        this.emisor = emisor;
    }

    private static long negocio() {
        return ContextoActual.negocioIdRequerido();
    }

    private static long actor() {
        return ContextoActual.requerido().cuentaId();
    }

    // ---------- Empleados ----------

    @Transactional
    public EmpleadoCreado crearEmpleado(String correo, String nombre, String telefono, long rolId, Set<Long> locales) {
        long negocioId = negocio();
        Map<String, Object> rol = rolDelNegocio(negocioId, rolId);
        if ((Boolean) rol.get("es_dueno")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Para nombrar a un dueño usa la opción de dueños.");
        }
        if (!(Boolean) rol.get("activo")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Ese rol está desactivado.");
        }
        validarLocales(negocioId, locales);
        String temporal = politica.generarTemporal();
        long cuentaId = insertarCuenta(correo, nombre, telefono, temporal);
        long membresiaId = insertarMembresia(negocioId, cuentaId, rolId, locales);
        emisor.accion(negocioId, actor(), "EMPLEADO_CREADO", Map.of("membresiaId", membresiaId, "rolId", rolId));
        return new EmpleadoCreado(membresiaId, cuentaId, temporal);
    }

    /** Cambia rol, locales o estado. Rige desde la siguiente petición; desactivar cierra sus sesiones (RF-04, 06, 09). */
    @Transactional
    public void actualizarEmpleado(long membresiaId, Optional<Long> rolId, Optional<Set<Long>> locales, Optional<Boolean> activa) {
        long negocioId = negocio();
        Map<String, Object> m = membresiaDelNegocio(negocioId, membresiaId);
        if ((Boolean) m.get("es_dueno")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Un dueño se administra desde la opción de dueños.");
        }
        if (rolId.isPresent()) {
            Map<String, Object> rol = rolDelNegocio(negocioId, rolId.get());
            if ((Boolean) rol.get("es_dueno") || !(Boolean) rol.get("activo")) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "No se puede asignar ese rol.");
            }
            jdbc.sql("UPDATE membresia SET rol_id = :r WHERE negocio_id = :n AND id = :m")
                    .param("r", rolId.get()).param("n", negocioId).param("m", membresiaId).update();
        }
        if (locales.isPresent()) {
            validarLocales(negocioId, locales.get());
            jdbc.sql("DELETE FROM membresia_local WHERE negocio_id = :n AND membresia_id = :m")
                    .param("n", negocioId).param("m", membresiaId).update();
            asignarLocales(negocioId, membresiaId, locales.get());
        }
        if (activa.isPresent()) {
            jdbc.sql("UPDATE membresia SET activa = :a WHERE negocio_id = :n AND id = :m")
                    .param("a", activa.get()).param("n", negocioId).param("m", membresiaId).update();
            if (!activa.get()) {
                sesiones.cerrarTodas(((Number) m.get("cuenta_id")).longValue(), Optional.empty());
            }
        }
        emisor.accion(negocioId, actor(), "EMPLEADO_ACTUALIZADO", Map.of("membresiaId", membresiaId));
    }

    /** Nueva contraseña temporal para un empleado (RF-11); cierra sus sesiones. */
    @Transactional
    public String restablecerClave(long membresiaId) {
        long negocioId = negocio();
        Map<String, Object> m = membresiaDelNegocio(negocioId, membresiaId);
        if ((Boolean) m.get("es_dueno")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La recuperación de un dueño se hace por correo o con el soporte.");
        }
        long cuentaId = ((Number) m.get("cuenta_id")).longValue();
        String temporal = politica.generarTemporal();
        jdbc.sql("""
                UPDATE cuenta SET hash_clave = :h, clave_temporal = true, clave_temporal_vence_en = :vence,
                       intentos_fallidos = 0, bloqueada_hasta = NULL WHERE id = :id
                """).param("h", claves.hashear(temporal))
                .param("vence", Timestamp.from(reloj.instant().plus(VIGENCIA_CLAVE_TEMPORAL))).param("id", cuentaId).update();
        sesiones.cerrarTodas(cuentaId, Optional.empty());
        emisor.accion(negocioId, actor(), "CLAVE_EMPLEADO_RESTABLECIDA", Map.of("membresiaId", membresiaId));
        return temporal;
    }

    /** Cambia el correo de un empleado y avisa al correo anterior (RF-12). */
    @Transactional
    public void cambiarCorreo(long membresiaId, String correoNuevo) {
        long negocioId = negocio();
        Map<String, Object> m = membresiaDelNegocio(negocioId, membresiaId);
        long cuentaId = ((Number) m.get("cuenta_id")).longValue();
        String anterior = jdbc.sql("SELECT correo FROM cuenta WHERE id = :id").param("id", cuentaId).query(String.class).single();
        try {
            jdbc.sql("UPDATE cuenta SET correo = :c WHERE id = :id").param("c", correoNuevo.trim()).param("id", cuentaId).update();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CORREO_YA_EXISTE);
        }
        sesiones.cerrarTodas(cuentaId, Optional.empty());
        emisor.correo(negocioId, "correo-cambiado", anterior, Map.of("correoNuevo", correoNuevo.trim()));
        emisor.accion(negocioId, actor(), "CORREO_EMPLEADO_CAMBIADO", Map.of("membresiaId", membresiaId));
    }

    public List<MiembroEquipo> listarEquipo() {
        long negocioId = negocio();
        return jdbc.sql("""
                SELECT m.id AS membresia_id, c.id AS cuenta_id, c.nombre, c.correo, c.telefono, r.id AS rol_id,
                       r.nombre AS rol, r.es_dueno, m.activa,
                       coalesce((SELECT array_agg(ml.local_id ORDER BY ml.local_id) FROM membresia_local ml
                                 WHERE ml.negocio_id = m.negocio_id AND ml.membresia_id = m.id), '{}') AS locales
                FROM membresia m JOIN cuenta c ON c.id = m.cuenta_id
                JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id
                WHERE m.negocio_id = :n ORDER BY r.es_dueno DESC, c.nombre
                """).param("n", negocioId)
                .query((rs, i) -> new MiembroEquipo(rs.getLong("membresia_id"), rs.getLong("cuenta_id"), rs.getString("nombre"),
                        rs.getString("correo"), rs.getString("telefono"), rs.getLong("rol_id"), rs.getString("rol"),
                        rs.getBoolean("es_dueno"), rs.getBoolean("activa"),
                        List.of((Long[]) rs.getArray("locales").getArray())))
                .list();
    }

    // ---------- Roles ----------

    public List<RolVista> listarRoles() {
        long negocioId = negocio();
        return jdbc.sql("SELECT id, nombre, es_dueno, activo FROM rol WHERE negocio_id = :n ORDER BY es_dueno DESC, nombre")
                .param("n", negocioId)
                .query((rs, i) -> new RolVista(rs.getLong("id"), rs.getString("nombre"), rs.getBoolean("es_dueno"),
                        rs.getBoolean("activo"), permisosDe(negocioId, rs.getLong("id"), rs.getBoolean("es_dueno"))))
                .list();
    }

    @Transactional
    public long crearRol(String nombre, Set<String> permisos) {
        long negocioId = negocio();
        Set<String> validos = validarPermisos(permisos);
        long id;
        try {
            id = jdbc.sql("INSERT INTO rol (negocio_id, nombre) VALUES (:n, :nombre) RETURNING id")
                    .param("n", negocioId).param("nombre", nombre.trim()).query(Long.class).single();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe un rol con ese nombre.");
        }
        guardarPermisos(negocioId, id, validos);
        emisor.accion(negocioId, actor(), "ROL_CREADO", Map.of("rolId", id));
        return id;
    }

    @Transactional
    public void actualizarRol(long rolId, Optional<String> nombre, Optional<Set<String>> permisos, Optional<Boolean> activo) {
        long negocioId = negocio();
        Map<String, Object> rol = rolDelNegocio(negocioId, rolId);
        if ((Boolean) rol.get("es_dueno")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "El rol Dueño no se edita ni se desactiva.");
        }
        if (nombre.isPresent()) {
            try {
                jdbc.sql("UPDATE rol SET nombre = :nombre WHERE negocio_id = :n AND id = :id")
                        .param("nombre", nombre.get().trim()).param("n", negocioId).param("id", rolId).update();
            } catch (DuplicateKeyException e) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Ya existe un rol con ese nombre.");
            }
        }
        if (permisos.isPresent()) {
            Set<String> validos = validarPermisos(permisos.get());
            jdbc.sql("DELETE FROM rol_permiso WHERE negocio_id = :n AND rol_id = :id").param("n", negocioId).param("id", rolId).update();
            guardarPermisos(negocioId, rolId, validos);
        }
        if (activo.isPresent()) {
            if (!activo.get() && contarMiembrosActivos(negocioId, rolId) > 0) {
                throw new ErrorNegocio(CodigoError.CONFLICTO, "Cambia primero el rol de quienes lo tienen asignado.");
            }
            jdbc.sql("UPDATE rol SET activo = :a WHERE negocio_id = :n AND id = :id")
                    .param("a", activo.get()).param("n", negocioId).param("id", rolId).update();
        }
        emisor.accion(negocioId, actor(), "ROL_ACTUALIZADO", Map.of("rolId", rolId));
    }

    private long contarMiembrosActivos(long negocioId, long rolId) {
        return jdbc.sql("SELECT count(*) FROM membresia WHERE negocio_id = :n AND rol_id = :r AND activa")
                .param("n", negocioId).param("r", rolId).query(Long.class).single();
    }

    // ---------- Dueños (RF-07) ----------

    @Transactional
    public void nombrarDueno(long membresiaId) {
        long negocioId = negocio();
        Map<String, Object> m = membresiaDelNegocio(negocioId, membresiaId);
        long rolDueno = rolDueno(negocioId);
        jdbc.sql("UPDATE membresia SET rol_id = :r, activa = true WHERE negocio_id = :n AND id = :m")
                .param("r", rolDueno).param("n", negocioId).param("m", membresiaId).update();
        avisarDuenos(negocioId, "dueno-nombrado", Map.of("cuenta", m.get("nombre")), ((Number) m.get("cuenta_id")).longValue());
        emisor.accion(negocioId, actor(), "DUENO_NOMBRADO", Map.of("membresiaId", membresiaId));
    }

    /**
     * Quita el rol de dueño y le asigna otro rol. Siempre debe quedar al menos un dueño activo: se bloquea la fila del
     * rol Dueño del negocio para que dos quitas simultáneas no dejen el negocio sin dueño.
     */
    @Transactional
    public void quitarDueno(long membresiaId, long rolNuevoId) {
        long negocioId = negocio();
        long rolDueno = jdbc.sql("SELECT id FROM rol WHERE negocio_id = :n AND es_dueno FOR UPDATE")
                .param("n", negocioId).query(Long.class).single();
        Map<String, Object> m = membresiaDelNegocio(negocioId, membresiaId);
        if (!(Boolean) m.get("es_dueno")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Esa persona no es dueña.");
        }
        long duenosActivos = contarMiembrosActivos(negocioId, rolDueno);
        if (duenosActivos <= 1) {
            throw new ErrorNegocio(CodigoError.ULTIMO_DUENO);
        }
        Map<String, Object> rolNuevo = rolDelNegocio(negocioId, rolNuevoId);
        if ((Boolean) rolNuevo.get("es_dueno") || !(Boolean) rolNuevo.get("activo")) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "No se puede asignar ese rol.");
        }
        jdbc.sql("UPDATE membresia SET rol_id = :r WHERE negocio_id = :n AND id = :m")
                .param("r", rolNuevoId).param("n", negocioId).param("m", membresiaId).update();
        avisarDuenos(negocioId, "dueno-quitado", Map.of("cuenta", m.get("nombre")), -1);
        emisor.accion(negocioId, actor(), "DUENO_QUITADO", Map.of("membresiaId", membresiaId));
    }

    private void avisarDuenos(long negocioId, String plantilla, Map<String, Object> datos, long exceptoCuenta) {
        List<String> correos = jdbc.sql("""
                SELECT c.correo FROM membresia m JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id AND r.es_dueno
                JOIN cuenta c ON c.id = m.cuenta_id WHERE m.negocio_id = :n AND m.activa AND c.id <> :excepto
                """).param("n", negocioId).param("excepto", exceptoCuenta).query(String.class).list();
        correos.forEach(correo -> emisor.correo(negocioId, plantilla, correo, datos));
    }

    // ---------- Registro de ingresos (RF-53) ----------

    public record Ingreso(String correo, java.time.Instant ocurridoEn, String ip, String dispositivo, String resultado) {
    }

    public List<Ingreso> registroDeIngresos(int limite, int desplazamiento) {
        return jdbc.sql("""
                SELECT correo, ocurrido_en, ip, dispositivo, resultado FROM intento_ingreso
                WHERE negocio_id = :n ORDER BY ocurrido_en DESC, id DESC LIMIT :limite OFFSET :desplazamiento
                """).param("n", negocio()).param("limite", Math.min(Math.max(limite, 1), 200))
                .param("desplazamiento", Math.max(desplazamiento, 0))
                .query((rs, i) -> new Ingreso(rs.getString("correo"), rs.getTimestamp("ocurrido_en").toInstant(),
                        rs.getString("ip"), rs.getString("dispositivo"), rs.getString("resultado"))).list();
    }

    // ---------- Apoyo ----------

    long insertarCuenta(String correo, String nombre, String telefono, String claveTemporal) {
        try {
            return jdbc.sql("""
                    INSERT INTO cuenta (tipo, correo, nombre, telefono, hash_clave, clave_temporal, clave_temporal_vence_en)
                    VALUES ('NEGOCIO', :correo, :nombre, :telefono, :hash, true, :vence) RETURNING id
                    """).param("correo", correo.trim()).param("nombre", nombre.trim()).param("telefono", telefono)
                    .param("hash", claves.hashear(claveTemporal))
                    .param("vence", Timestamp.from(reloj.instant().plus(VIGENCIA_CLAVE_TEMPORAL)))
                    .query(Long.class).single();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CORREO_YA_EXISTE);
        }
    }

    long insertarMembresia(long negocioId, long cuentaId, long rolId, Set<Long> locales) {
        long id = jdbc.sql("INSERT INTO membresia (negocio_id, cuenta_id, rol_id) VALUES (:n, :c, :r) RETURNING id")
                .param("n", negocioId).param("c", cuentaId).param("r", rolId).query(Long.class).single();
        asignarLocales(negocioId, id, locales);
        return id;
    }

    private void asignarLocales(long negocioId, long membresiaId, Set<Long> locales) {
        for (Long local : locales) {
            jdbc.sql("INSERT INTO membresia_local (negocio_id, membresia_id, local_id) VALUES (:n, :m, :l)")
                    .param("n", negocioId).param("m", membresiaId).param("l", local).update();
        }
    }

    private void validarLocales(long negocioId, Set<Long> locales) {
        if (locales.isEmpty()) {
            return;
        }
        long validos = jdbc.sql("SELECT count(*) FROM local_ref WHERE negocio_id = :n AND activo AND local_id IN (:ids)")
                .param("n", negocioId).param("ids", locales).query(Long.class).single();
        if (validos != locales.size()) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Alguno de los locales no existe o está desactivado.");
        }
    }

    private Set<String> validarPermisos(Set<String> permisos) {
        Set<String> asignables = Permiso.asignables().stream().map(Enum::name).collect(Collectors.toSet());
        Set<String> todos = Permiso.todos().stream().map(Enum::name).collect(Collectors.toSet());
        for (String permiso : permisos) {
            if (!todos.contains(permiso)) {
                throw new ErrorNegocio(CodigoError.VALIDACION, "El permiso " + permiso + " no existe.");
            }
            if (!asignables.contains(permiso)) {
                throw new ErrorNegocio(CodigoError.PERMISO_RESERVADO, "El permiso " + permiso + " solo lo tiene el Dueño.");
            }
        }
        return Set.copyOf(permisos);
    }

    private void guardarPermisos(long negocioId, long rolId, Set<String> permisos) {
        for (String permiso : permisos) {
            jdbc.sql("INSERT INTO rol_permiso (negocio_id, rol_id, permiso) VALUES (:n, :r, :p)")
                    .param("n", negocioId).param("r", rolId).param("p", permiso).update();
        }
    }

    private Set<String> permisosDe(long negocioId, long rolId, boolean esDueno) {
        if (esDueno) {
            return Permiso.todos().stream().map(Enum::name).collect(Collectors.toUnmodifiableSet());
        }
        return Set.copyOf(jdbc.sql("SELECT permiso FROM rol_permiso WHERE negocio_id = :n AND rol_id = :r")
                .param("n", negocioId).param("r", rolId).query(String.class).list());
    }

    private Map<String, Object> rolDelNegocio(long negocioId, long rolId) {
        Map<String, Object> rol = jdbc.sql("SELECT id, es_dueno, activo FROM rol WHERE negocio_id = :n AND id = :id")
                .param("n", negocioId).param("id", rolId).query().listOfRows().stream().findFirst().orElse(null);
        if (rol == null) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        return rol;
    }

    private long rolDueno(long negocioId) {
        return jdbc.sql("SELECT id FROM rol WHERE negocio_id = :n AND es_dueno").param("n", negocioId).query(Long.class).single();
    }

    private Map<String, Object> membresiaDelNegocio(long negocioId, long membresiaId) {
        Map<String, Object> m = jdbc.sql("""
                SELECT m.id, m.cuenta_id, r.es_dueno, c.nombre FROM membresia m
                JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id
                JOIN cuenta c ON c.id = m.cuenta_id
                WHERE m.negocio_id = :n AND m.id = :m
                """).param("n", negocioId).param("m", membresiaId).query().listOfRows().stream().findFirst().orElse(null);
        if (m == null) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        return m;
    }
}
