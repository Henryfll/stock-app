package ec.stockapp.identidadacceso.cuenta;

import ec.stockapp.identidadacceso.clave.HashClaves;
import ec.stockapp.identidadacceso.clave.PoliticaClaves;
import ec.stockapp.identidadacceso.eventos.Emisor;
import ec.stockapp.identidadacceso.sesion.ServicioSesiones;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.CifradoSecretos;
import ec.stockapp.kernel.seguridad.Totp;
import org.springframework.beans.factory.ObjectProvider;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Inicio de sesión, bloqueo, contraseñas y recuperación de acceso (RF-46, 49 a 54). */
@Service
public class ServicioAutenticacion {

    public static final int INTENTOS_PARA_BLOQUEAR = 5;
    public static final Duration DURACION_BLOQUEO = Duration.ofMinutes(15);
    public static final Duration VIGENCIA_REAUTENTICACION = Duration.ofMinutes(5);
    public static final Duration VIGENCIA_RECUPERACION = Duration.ofHours(1);

    public record ResultadoLogin(String token, boolean claveTemporal, boolean terminosPendientes, String tipo) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final HashClaves claves;
    private final PoliticaClaves politica;
    private final ServicioSesiones sesiones;
    private final Emisor emisor;
    private final ObjectProvider<CifradoSecretos> cifrado;
    private final String versionTerminos;
    private final String urlBase;
    private final SecureRandom azar = new SecureRandom();

    public ServicioAutenticacion(JdbcClient jdbc, Clock reloj, HashClaves claves, PoliticaClaves politica,
            ServicioSesiones sesiones, Emisor emisor, ObjectProvider<CifradoSecretos> cifrado,
            @Value("${stockapp.terminos.version:2027-01}") String versionTerminos,
            @Value("${stockapp.url-base:https://app.stockapp.ec}") String urlBase) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.claves = claves;
        this.politica = politica;
        this.sesiones = sesiones;
        this.emisor = emisor;
        this.cifrado = cifrado;
        this.versionTerminos = versionTerminos;
        this.urlBase = urlBase;
    }

    /**
     * Inicia sesión. Los errores no distinguen entre correo inexistente y contraseña incorrecta. La transacción
     * confirma aunque el resultado sea un error, para que el contador de intentos y el registro de ingresos persistan.
     */
    @Transactional(noRollbackFor = ErrorNegocio.class)
    public ResultadoLogin iniciarSesion(String correo, String clave, String tipoEsperado, String ip, String dispositivo) {
        return iniciarSesion(correo, clave, null, tipoEsperado, ip, dispositivo);
    }

    /** Con {@code codigo} (TOTP) para administradores: contraseña y segundo factor se validan juntos y fallan igual. */
    @Transactional(noRollbackFor = ErrorNegocio.class)
    public ResultadoLogin iniciarSesion(String correo, String clave, String codigo, String tipoEsperado, String ip, String dispositivo) {
        Instant ahora = reloj.instant();
        Map<String, Object> c = jdbc.sql("""
                SELECT c.id, c.tipo, c.hash_clave, c.activa, c.intentos_fallidos, c.bloqueada_hasta,
                       c.clave_temporal, c.clave_temporal_vence_en, c.terminos_version, c.totp_secreto, c.totp_ultimo_paso, m.negocio_id
                FROM cuenta c LEFT JOIN membresia m ON m.cuenta_id = c.id
                WHERE lower(c.correo) = lower(:correo) AND c.tipo = :tipo FOR UPDATE OF c
                """).param("correo", correo).param("tipo", tipoEsperado).query().listOfRows().stream().findFirst().orElse(null);
        if (c == null) {
            claves.gastarTiempoComoSiVerificara(clave);
            registrarIntento(null, null, correo, ahora, ip, dispositivo, "CREDENCIALES");
            throw credenciales();
        }
        long cuentaId = ((Number) c.get("id")).longValue();
        Long negocioId = c.get("negocio_id") == null ? null : ((Number) c.get("negocio_id")).longValue();
        Timestamp bloqueada = (Timestamp) c.get("bloqueada_hasta");
        if (bloqueada != null && bloqueada.toInstant().isAfter(ahora)) {
            registrarIntento(cuentaId, negocioId, correo, ahora, ip, dispositivo, "BLOQUEADA");
            throw new ErrorNegocio(CodigoError.CUENTA_BLOQUEADA);
        }
        boolean claveOk = (Boolean) c.get("activa") && claves.coincide(clave, (String) c.get("hash_clave"));
        long pasoTotp = -1;
        if (claveOk && "ADMINISTRADOR".equals(c.get("tipo"))) {
            pasoTotp = verificarTotp(cuentaId, (String) c.get("totp_secreto"), codigo, ((Number) c.get("totp_ultimo_paso")).longValue(), ahora);
            claveOk = pasoTotp >= 0;
        }
        if (!claveOk) {
            registrarFallo(cuentaId, negocioId, correo, (Integer) c.get("intentos_fallidos"), ahora, ip, dispositivo);
            throw credenciales();
        }
        Timestamp vence = (Timestamp) c.get("clave_temporal_vence_en");
        if ((Boolean) c.get("clave_temporal") && vence != null && vence.toInstant().isBefore(ahora)) {
            registrarIntento(cuentaId, negocioId, correo, ahora, ip, dispositivo, "CLAVE_TEMPORAL_VENCIDA");
            throw new ErrorNegocio(CodigoError.CLAVE_TEMPORAL_VENCIDA);
        }
        jdbc.sql("UPDATE cuenta SET intentos_fallidos = 0, bloqueada_hasta = NULL WHERE id = :id").param("id", cuentaId).update();
        if (pasoTotp >= 0) {
            jdbc.sql("UPDATE cuenta SET totp_ultimo_paso = :p WHERE id = :id").param("p", pasoTotp).param("id", cuentaId).update();
        }
        registrarIntento(cuentaId, negocioId, correo, ahora, ip, dispositivo, "EXITO");
        String token = sesiones.abrir(cuentaId, (String) c.get("tipo"), dispositivo, ip);
        return new ResultadoLogin(token, (Boolean) c.get("clave_temporal"),
                !versionTerminos.equals(c.get("terminos_version")), (String) c.get("tipo"));
    }

    /** Devuelve el paso aceptado, o -1. Sin clave de cifrado configurada, ningún administrador puede ingresar. */
    private long verificarTotp(long cuentaId, String secretoCifrado, String codigo, long ultimoPaso, Instant ahora) {
        CifradoSecretos c = cifrado.getIfAvailable();
        if (c == null || secretoCifrado == null) {
            return -1;
        }
        return Totp.verificar(c.descifrar(secretoCifrado, "cuenta:" + cuentaId), codigo, ahora, ultimoPaso);
    }

    /**
     * Confirma de nuevo la identidad del administrador (contraseña y TOTP) para las acciones sensibles (AD-06). Los
     * fallos cuentan para el bloqueo como en el ingreso; un éxito vale {@link #VIGENCIA_REAUTENTICACION}.
     */
    @Transactional(noRollbackFor = ErrorNegocio.class)
    public long reautenticar(long cuentaId, long sesionId, String clave, String codigo, String ip) {
        Instant ahora = reloj.instant();
        Map<String, Object> c = jdbc.sql("""
                SELECT correo, tipo, hash_clave, intentos_fallidos, bloqueada_hasta, totp_secreto, totp_ultimo_paso
                FROM cuenta WHERE id = :id FOR UPDATE
                """).param("id", cuentaId).query().singleRow();
        if (!"ADMINISTRADOR".equals(c.get("tipo"))) {
            throw new ErrorNegocio(CodigoError.PERMISO_DENEGADO);
        }
        Timestamp bloqueada = (Timestamp) c.get("bloqueada_hasta");
        if (bloqueada != null && bloqueada.toInstant().isAfter(ahora)) {
            throw new ErrorNegocio(CodigoError.CUENTA_BLOQUEADA);
        }
        long paso = claves.coincide(clave, (String) c.get("hash_clave"))
                ? verificarTotp(cuentaId, (String) c.get("totp_secreto"), codigo, ((Number) c.get("totp_ultimo_paso")).longValue(), ahora)
                : -1;
        if (paso < 0) {
            registrarFallo(cuentaId, null, (String) c.get("correo"), (Integer) c.get("intentos_fallidos"), ahora, ip, "reautenticación");
            throw new ErrorNegocio(CodigoError.CREDENCIALES_INVALIDAS);
        }
        jdbc.sql("UPDATE cuenta SET intentos_fallidos = 0, totp_ultimo_paso = :p WHERE id = :id").param("p", paso).param("id", cuentaId).update();
        sesiones.marcarReautenticada(sesionId, VIGENCIA_REAUTENTICACION);
        return ahora.plus(VIGENCIA_REAUTENTICACION).getEpochSecond();
    }

    private void registrarFallo(long cuentaId, Long negocioId, String correo, int previos, Instant ahora, String ip, String dispositivo) {
        int intentos = previos + 1;
        boolean bloquear = intentos >= INTENTOS_PARA_BLOQUEAR;
        jdbc.sql("UPDATE cuenta SET intentos_fallidos = :i, bloqueada_hasta = :hasta WHERE id = :id")
                .param("i", bloquear ? 0 : intentos)
                .param("hasta", bloquear ? Timestamp.from(ahora.plus(DURACION_BLOQUEO)) : null)
                .param("id", cuentaId).update();
        registrarIntento(cuentaId, negocioId, correo, ahora, ip, dispositivo, bloquear ? "BLOQUEO" : "CREDENCIALES");
        if (bloquear && negocioId != null) {
            avisarBloqueoADuenos(negocioId, correo);
        }
    }

    private void avisarBloqueoADuenos(long negocioId, String correoBloqueado) {
        List<String> duenos = jdbc.sql("""
                SELECT c.correo FROM membresia m JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id AND r.es_dueno
                JOIN cuenta c ON c.id = m.cuenta_id WHERE m.negocio_id = :n AND m.activa AND c.activa
                """).param("n", negocioId).query(String.class).list();
        for (String dueno : duenos) {
            emisor.correo(negocioId, "cuenta-bloqueada", dueno, Map.of("cuentaBloqueada", correoBloqueado, "minutos", 15));
        }
    }

    private void registrarIntento(Long cuentaId, Long negocioId, String correo, Instant ahora, String ip, String dispositivo, String resultado) {
        jdbc.sql("""
                INSERT INTO intento_ingreso (cuenta_id, negocio_id, correo, ocurrido_en, ip, dispositivo, resultado)
                VALUES (:cuenta, :negocio, :correo, :ahora, :ip, :dispositivo, :resultado)
                """).param("cuenta", cuentaId).param("negocio", negocioId).param("correo", correo)
                .param("ahora", Timestamp.from(ahora)).param("ip", ip).param("dispositivo", dispositivo)
                .param("resultado", resultado).update();
    }

    private static ErrorNegocio credenciales() {
        return new ErrorNegocio(CodigoError.CREDENCIALES_INVALIDAS);
    }

    /** Cambia la contraseña propia y cierra las demás sesiones (RF-50). También sirve para reemplazar la temporal. */
    @Transactional
    public void cambiarClave(long cuentaId, String claveActual, String claveNueva, Optional<Long> sesionActual) {
        Map<String, Object> c = jdbc.sql("SELECT hash_clave FROM cuenta WHERE id = :id FOR UPDATE").param("id", cuentaId).query().singleRow();
        if (!claves.coincide(claveActual, (String) c.get("hash_clave"))) {
            throw new ErrorNegocio(CodigoError.CREDENCIALES_INVALIDAS, "La contraseña actual no es correcta.");
        }
        politica.validar(claveNueva);
        if (claves.coincide(claveNueva, (String) c.get("hash_clave"))) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La nueva contraseña debe ser distinta de la actual.");
        }
        jdbc.sql("UPDATE cuenta SET hash_clave = :h, clave_temporal = false, clave_temporal_vence_en = NULL WHERE id = :id")
                .param("h", claves.hashear(claveNueva)).param("id", cuentaId).update();
        sesiones.cerrarTodas(cuentaId, sesionActual);
        accionDeCuenta(cuentaId, "CLAVE_CAMBIADA");
    }

    @Transactional
    public void aceptarTerminos(long cuentaId) {
        jdbc.sql("UPDATE cuenta SET terminos_version = :v, terminos_aceptados_en = :ahora WHERE id = :id")
                .param("v", versionTerminos).param("ahora", Timestamp.from(reloj.instant())).param("id", cuentaId).update();
        accionDeCuenta(cuentaId, "TERMINOS_ACEPTADOS");
    }

    @Transactional
    public void marcarRecorridoVisto(long cuentaId) {
        jdbc.sql("UPDATE cuenta SET recorrido_visto = true WHERE id = :id").param("id", cuentaId).update();
    }

    private void accionDeCuenta(long cuentaId, String accion) {
        Long negocioId = jdbc.sql("SELECT negocio_id FROM membresia WHERE cuenta_id = :id").param("id", cuentaId)
                .query(Long.class).optional().orElse(null);
        emisor.accion(negocioId, cuentaId, accion, Map.of());
    }

    /**
     * Pide un enlace de recuperación (RF-54). Responde igual exista o no el correo. En la tabla solo se guarda el hash
     * del token. El enlace viaja en el evento de correo, que vive en la bandeja de salida hasta que la limpieza
     * periódica (sección 9.4) lo borra; por eso el enlace vence en una hora y se usa una sola vez.
     */
    @Transactional
    public void solicitarRecuperacion(String correo) {
        Map<String, Object> c = jdbc.sql("""
                SELECT c.id, c.correo, c.activa, m.negocio_id FROM cuenta c LEFT JOIN membresia m ON m.cuenta_id = c.id
                WHERE lower(c.correo) = lower(:correo) AND c.tipo = 'NEGOCIO'
                """).param("correo", correo).query().listOfRows().stream().findFirst().orElse(null);
        if (c == null || !(Boolean) c.get("activa")) {
            return;
        }
        byte[] bytes = new byte[32];
        azar.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant ahora = reloj.instant();
        jdbc.sql("INSERT INTO token_recuperacion (cuenta_id, token_hash, expira_en) VALUES (:c, :h, :e)")
                .param("c", c.get("id")).param("h", ServicioSesiones.hash(token))
                .param("e", Timestamp.from(ahora.plus(VIGENCIA_RECUPERACION))).update();
        Long negocioId = c.get("negocio_id") == null ? null : ((Number) c.get("negocio_id")).longValue();
        emisor.correo(negocioId, "recuperar-acceso", (String) c.get("correo"),
                Map.of("enlace", urlBase + "/recuperar?token=" + token, "vigenciaMinutos", VIGENCIA_RECUPERACION.toMinutes()));
    }

    /** Usa el enlace una sola vez, fija la nueva contraseña y cierra todas las sesiones (RF-54). */
    @Transactional
    public void restablecerConToken(String token, String claveNueva) {
        Instant ahora = reloj.instant();
        Map<String, Object> t = jdbc.sql("""
                SELECT id, cuenta_id, expira_en, usado_en FROM token_recuperacion WHERE token_hash = :h FOR UPDATE
                """).param("h", ServicioSesiones.hash(token)).query().listOfRows().stream().findFirst().orElse(null);
        if (t == null || t.get("usado_en") != null || ((Timestamp) t.get("expira_en")).toInstant().isBefore(ahora)) {
            throw new ErrorNegocio(CodigoError.ENLACE_INVALIDO);
        }
        politica.validar(claveNueva);
        long cuentaId = ((Number) t.get("cuenta_id")).longValue();
        jdbc.sql("UPDATE token_recuperacion SET usado_en = :ahora WHERE id = :id")
                .param("ahora", Timestamp.from(ahora)).param("id", t.get("id")).update();
        jdbc.sql("""
                UPDATE cuenta SET hash_clave = :h, clave_temporal = false, clave_temporal_vence_en = NULL,
                       intentos_fallidos = 0, bloqueada_hasta = NULL WHERE id = :id
                """).param("h", claves.hashear(claveNueva)).param("id", cuentaId).update();
        sesiones.cerrarTodas(cuentaId, Optional.empty());
        accionDeCuenta(cuentaId, "ACCESO_RECUPERADO");
    }
}
