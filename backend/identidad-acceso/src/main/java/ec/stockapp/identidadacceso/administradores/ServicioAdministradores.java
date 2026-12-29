package ec.stockapp.identidadacceso.administradores;

import ec.stockapp.identidadacceso.clave.HashClaves;
import ec.stockapp.identidadacceso.clave.PoliticaClaves;
import ec.stockapp.identidadacceso.eventos.Emisor;
import ec.stockapp.identidadacceso.sesion.ServicioSesiones;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.CifradoSecretos;
import ec.stockapp.kernel.seguridad.Totp;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cuentas de los administradores de la plataforma (BE-25). Se crean por script, nunca desde una pantalla de
 * registro; cada una tiene contraseña y TOTP, y uno restablece el acceso del otro (RF-59).
 */
@Service
public class ServicioAdministradores {

    public static final Duration VIGENCIA_CLAVE_TEMPORAL = Duration.ofDays(7);

    /** La contraseña y el enlace TOTP se muestran una sola vez; no se guardan en claro ni salen en ningún registro. */
    public record AdministradorNuevo(long cuentaId, String claveTemporal, String secretoTotp, String uriTotp) {
    }

    public record Administrador(long id, String nombre, String correo, boolean activa) {
    }

    private final JdbcClient jdbc;
    private final Clock reloj;
    private final HashClaves claves;
    private final PoliticaClaves politica;
    private final ServicioSesiones sesiones;
    private final Emisor emisor;
    private final ObjectProvider<CifradoSecretos> cifrado;
    private final String versionTerminos;
    private final String emisorTotp;

    public ServicioAdministradores(JdbcClient jdbc, Clock reloj, HashClaves claves, PoliticaClaves politica, ServicioSesiones sesiones,
            Emisor emisor, ObjectProvider<CifradoSecretos> cifrado, @Value("${stockapp.terminos.version:2027-01}") String versionTerminos,
            @Value("${stockapp.totp.emisor:StockApp}") String emisorTotp) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.claves = claves;
        this.politica = politica;
        this.sesiones = sesiones;
        this.emisor = emisor;
        this.cifrado = cifrado;
        this.versionTerminos = versionTerminos;
        this.emisorTotp = emisorTotp;
    }

    private CifradoSecretos cifrado() {
        CifradoSecretos c = cifrado.getIfAvailable();
        if (c == null) {
            throw new IllegalStateException("Falta stockapp.totp.clave-cifrado: no se pueden crear administradores");
        }
        return c;
    }

    @Transactional
    public AdministradorNuevo crear(String correo, String nombre) {
        String temporal = politica.generarTemporal();
        byte[] secreto = Totp.generarSecreto();
        long id;
        try {
            // El secreto se cifra con el id de la cuenta como contexto; se inserta primero y se cifra después.
            id = jdbc.sql("""
                    INSERT INTO cuenta (tipo, correo, nombre, hash_clave, clave_temporal, clave_temporal_vence_en,
                                        terminos_version, terminos_aceptados_en, totp_secreto)
                    VALUES ('ADMINISTRADOR', :correo, :nombre, :hash, true, :vence, :terminos, :ahora, 'pendiente') RETURNING id
                    """).param("correo", correo.trim()).param("nombre", nombre.trim()).param("hash", claves.hashear(temporal))
                    .param("vence", Timestamp.from(reloj.instant().plus(VIGENCIA_CLAVE_TEMPORAL)))
                    .param("terminos", versionTerminos).param("ahora", Timestamp.from(reloj.instant()))
                    .query(Long.class).single();
        } catch (DuplicateKeyException e) {
            throw new ErrorNegocio(CodigoError.CORREO_YA_EXISTE);
        }
        guardarSecreto(id, secreto);
        emisor.accionAdmin(null, null, "ADMINISTRADOR_CREADO", Map.of("cuentaId", id));
        return new AdministradorNuevo(id, temporal, Totp.aBase32(secreto), Totp.uriDeAprovisionamiento(emisorTotp, correo.trim(), secreto));
    }

    private void guardarSecreto(long id, byte[] secreto) {
        jdbc.sql("UPDATE cuenta SET totp_secreto = :s, totp_ultimo_paso = -1 WHERE id = :id")
                .param("s", cifrado().cifrar(secreto, "cuenta:" + id)).param("id", id).update();
    }

    public List<Administrador> listar() {
        return jdbc.sql("SELECT id, nombre, correo, activa FROM cuenta WHERE tipo = 'ADMINISTRADOR' ORDER BY id")
                .query((rs, i) -> new Administrador(rs.getLong("id"), rs.getString("nombre"), rs.getString("correo"), rs.getBoolean("activa")))
                .list();
    }

    /**
     * Un administrador restablece el acceso del otro (AD-04): contraseña temporal y TOTP nuevos, sesiones cerradas y
     * bloqueo levantado. Nadie puede restablecerse a sí mismo: para eso existe el otro administrador.
     */
    @Transactional
    public AdministradorNuevo restablecer(long objetivoId, long porCuentaId) {
        if (objetivoId == porCuentaId) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "No puedes restablecer tu propio acceso: pídeselo al otro administrador.");
        }
        Map<String, Object> o = jdbc.sql("SELECT correo, activa FROM cuenta WHERE id = :id AND tipo = 'ADMINISTRADOR' FOR UPDATE")
                .param("id", objetivoId).query().listOfRows().stream().findFirst().orElse(null);
        if (o == null) {
            throw new ErrorNegocio(CodigoError.NO_ENCONTRADO);
        }
        String temporal = politica.generarTemporal();
        byte[] secreto = Totp.generarSecreto();
        jdbc.sql("""
                UPDATE cuenta SET hash_clave = :hash, clave_temporal = true, clave_temporal_vence_en = :vence,
                       intentos_fallidos = 0, bloqueada_hasta = NULL, activa = true WHERE id = :id
                """).param("hash", claves.hashear(temporal)).param("vence", Timestamp.from(reloj.instant().plus(VIGENCIA_CLAVE_TEMPORAL)))
                .param("id", objetivoId).update();
        guardarSecreto(objetivoId, secreto);
        sesiones.cerrarTodas(objetivoId, Optional.empty());
        emisor.accionAdmin(porCuentaId, null, "ADMINISTRADOR_RESTABLECIDO", Map.of("cuentaId", objetivoId));
        return new AdministradorNuevo(objetivoId, temporal, Totp.aBase32(secreto),
                Totp.uriDeAprovisionamiento(emisorTotp, (String) o.get("correo"), secreto));
    }
}
