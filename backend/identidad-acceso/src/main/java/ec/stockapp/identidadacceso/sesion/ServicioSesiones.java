package ec.stockapp.identidadacceso.sesion;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.permisos.Permiso;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sesiones opacas (sección 7.1): el token de 256 bits solo existe en la cookie del cliente; aquí se guarda su hash.
 * La introspección no usa caché: cada petición lee la base, así la revocación y el cambio de rol rigen de inmediato.
 */
@Service
public class ServicioSesiones {

    public static final Duration INACTIVIDAD_NEGOCIO = Duration.ofDays(30);
    public static final Duration INACTIVIDAD_ADMIN = Duration.ofMinutes(30);
    public static final Duration MAXIMO_ADMIN = Duration.ofHours(12);

    private static final Duration ACTUALIZAR_USO_NEGOCIO = Duration.ofHours(1);
    private static final Duration ACTUALIZAR_USO_ADMIN = Duration.ofMinutes(1);

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final String versionTerminos;
    private final SecureRandom azar = new SecureRandom();

    public ServicioSesiones(JdbcClient jdbc, Clock reloj, @Value("${stockapp.terminos.version:2027-01}") String versionTerminos) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.versionTerminos = versionTerminos;
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Abre una sesión y devuelve el token en claro, que solo se entrega una vez. */
    @Transactional
    public String abrir(long cuentaId, String tipo, String dispositivo, String ip) {
        byte[] bytes = new byte[32];
        azar.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant ahora = reloj.instant();
        jdbc.sql("""
                INSERT INTO sesion (cuenta_id, token_hash, tipo, dispositivo, ip, creada_en, ultimo_uso)
                VALUES (:cuenta, :hash, :tipo, :dispositivo, :ip, :ahora, :ahora)
                """)
                .param("cuenta", cuentaId).param("hash", hash(token)).param("tipo", tipo)
                .param("dispositivo", recortar(dispositivo, 200)).param("ip", recortar(ip, 60))
                .param("ahora", Timestamp.from(ahora)).update();
        return token;
    }

    @Transactional
    public Introspeccion introspeccionar(String token) {
        if (token == null || token.isBlank() || token.length() > 100) {
            throw new ErrorNegocio(CodigoError.NO_AUTENTICADO);
        }
        Instant ahora = reloj.instant();
        Map<String, Object> s = jdbc.sql("""
                SELECT s.id AS sesion_id, s.tipo, s.creada_en, s.ultimo_uso, s.revocada_en,
                       c.id AS cuenta_id, c.nombre, c.activa, c.bloqueada_hasta, c.clave_temporal,
                       c.terminos_version, s.reautenticada_hasta
                FROM sesion s JOIN cuenta c ON c.id = s.cuenta_id
                WHERE s.token_hash = :hash
                """).param("hash", hash(token)).query().listOfRows().stream().findFirst().orElse(null);
        if (s == null || s.get("revocada_en") != null || !(Boolean) s.get("activa")) {
            throw new ErrorNegocio(CodigoError.NO_AUTENTICADO);
        }
        boolean admin = "ADMINISTRADOR".equals(s.get("tipo"));
        Instant ultimoUso = ((java.sql.Timestamp) s.get("ultimo_uso")).toInstant();
        Instant creada = ((java.sql.Timestamp) s.get("creada_en")).toInstant();
        Duration inactividad = admin ? INACTIVIDAD_ADMIN : INACTIVIDAD_NEGOCIO;
        if (Duration.between(ultimoUso, ahora).compareTo(inactividad) > 0
                || (admin && Duration.between(creada, ahora).compareTo(MAXIMO_ADMIN) > 0)) {
            jdbc.sql("UPDATE sesion SET revocada_en = :ahora WHERE id = :id AND revocada_en IS NULL")
                    .param("ahora", Timestamp.from(ahora)).param("id", s.get("sesion_id")).update();
            throw new ErrorNegocio(CodigoError.NO_AUTENTICADO);
        }
        Duration cadaCuanto = admin ? ACTUALIZAR_USO_ADMIN : ACTUALIZAR_USO_NEGOCIO;
        if (Duration.between(ultimoUso, ahora).compareTo(cadaCuanto) > 0) {
            jdbc.sql("UPDATE sesion SET ultimo_uso = :ahora WHERE id = :id")
                    .param("ahora", Timestamp.from(ahora)).param("id", s.get("sesion_id")).update();
        }
        long sesionId = ((Number) s.get("sesion_id")).longValue();
        long cuentaId = ((Number) s.get("cuenta_id")).longValue();
        boolean terminosPendientes = !versionTerminos.equals(s.get("terminos_version"));
        return admin
                ? new Introspeccion(sesionId, cuentaId, "ADMINISTRADOR", (String) s.get("nombre"), null, null, false, null,
                        Set.of(), Set.of(), (Boolean) s.get("clave_temporal"), terminosPendientes,
                        s.get("reautenticada_hasta") == null ? null : ((Timestamp) s.get("reautenticada_hasta")).toInstant().getEpochSecond())
                : contextoDeNegocio(sesionId, cuentaId, (String) s.get("nombre"), (Boolean) s.get("clave_temporal"), terminosPendientes);
    }

    private Introspeccion contextoDeNegocio(long sesionId, long cuentaId, String nombre, boolean claveTemporal, boolean terminosPendientes) {
        Map<String, Object> m = jdbc.sql("""
                SELECT m.negocio_id, m.id AS membresia_id, m.activa, r.id AS rol_id, r.es_dueno, r.activo AS rol_activo,
                       coalesce(n.estado, 'ALTA_PENDIENTE') AS estado
                FROM membresia m
                JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id
                LEFT JOIN negocio_ref n ON n.negocio_id = m.negocio_id
                WHERE m.cuenta_id = :cuenta
                """).param("cuenta", cuentaId).query().listOfRows().stream().findFirst().orElse(null);
        if (m == null || !(Boolean) m.get("activa")) {
            throw new ErrorNegocio(CodigoError.NO_AUTENTICADO);
        }
        long negocioId = ((Number) m.get("negocio_id")).longValue();
        long membresiaId = ((Number) m.get("membresia_id")).longValue();
        boolean esDueno = (Boolean) m.get("es_dueno");
        Set<String> permisos;
        if (esDueno) {
            permisos = Permiso.todos().stream().map(Enum::name).collect(Collectors.toUnmodifiableSet());
        } else if (!(Boolean) m.get("rol_activo")) {
            permisos = Set.of();
        } else {
            permisos = Set.copyOf(jdbc.sql("SELECT permiso FROM rol_permiso WHERE negocio_id = :n AND rol_id = :r")
                    .param("n", negocioId).param("r", m.get("rol_id")).query(String.class).list());
        }
        Set<Long> locales = Set.copyOf(jdbc.sql("""
                SELECT ml.local_id FROM membresia_local ml
                JOIN local_ref l ON l.negocio_id = ml.negocio_id AND l.local_id = ml.local_id AND l.activo
                WHERE ml.negocio_id = :n AND ml.membresia_id = :m
                """).param("n", negocioId).param("m", membresiaId).query(Long.class).list());
        return new Introspeccion(sesionId, cuentaId, "NEGOCIO", nombre, negocioId, membresiaId, esDueno, (String) m.get("estado"),
                permisos, locales, claveTemporal, terminosPendientes, null);
    }

    /** Marca la sesión como reautenticada durante {@code vigencia}. */
    @Transactional
    public void marcarReautenticada(long sesionId, java.time.Duration vigencia) {
        jdbc.sql("UPDATE sesion SET reautenticada_hasta = :hasta WHERE id = :id")
                .param("hasta", Timestamp.from(reloj.instant().plus(vigencia))).param("id", sesionId).update();
    }

    @Transactional
    public void cerrar(String token) {
        jdbc.sql("UPDATE sesion SET revocada_en = :ahora WHERE token_hash = :hash AND revocada_en IS NULL")
                .param("ahora", Timestamp.from(reloj.instant())).param("hash", hash(token)).update();
    }

    /** Cierra todas las sesiones de la cuenta, salvo la indicada si se pide conservarla. */
    @Transactional
    public int cerrarTodas(long cuentaId, Optional<Long> conservarSesionId) {
        return jdbc.sql("""
                UPDATE sesion SET revocada_en = :ahora
                WHERE cuenta_id = :cuenta AND revocada_en IS NULL AND id <> :conservar
                """).param("ahora", Timestamp.from(reloj.instant())).param("cuenta", cuentaId)
                .param("conservar", conservarSesionId.orElse(-1L)).update();
    }

    public record SesionActiva(long id, String dispositivo, String ip, Instant creadaEn, Instant ultimoUso, boolean actual) {
    }

    public List<SesionActiva> listar(long cuentaId, Optional<Long> sesionActual) {
        return jdbc.sql("""
                SELECT id, dispositivo, ip, creada_en, ultimo_uso, id = :actual AS actual
                FROM sesion WHERE cuenta_id = :cuenta AND revocada_en IS NULL ORDER BY ultimo_uso DESC
                """).param("cuenta", cuentaId).param("actual", sesionActual.orElse(-1L))
                .query((rs, n) -> new SesionActiva(rs.getLong("id"), rs.getString("dispositivo"), rs.getString("ip"),
                        rs.getTimestamp("creada_en").toInstant(), rs.getTimestamp("ultimo_uso").toInstant(), rs.getBoolean("actual")))
                .list();
    }

    @Transactional
    public boolean cerrarPorId(long cuentaId, long sesionId) {
        return jdbc.sql("UPDATE sesion SET revocada_en = :ahora WHERE id = :id AND cuenta_id = :cuenta AND revocada_en IS NULL")
                .param("ahora", Timestamp.from(reloj.instant())).param("id", sesionId).param("cuenta", cuentaId).update() > 0;
    }

    private static String recortar(String texto, int max) {
        return texto == null ? null : texto.substring(0, Math.min(texto.length(), max));
    }
}
