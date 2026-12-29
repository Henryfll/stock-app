package ec.stockapp.identidadacceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.identidadacceso.administradores.ServicioAdministradores;
import ec.stockapp.identidadacceso.cuenta.ServicioAutenticacion;
import ec.stockapp.identidadacceso.sesion.ServicioSesiones;
import ec.stockapp.identidadacceso.soporte.BaseIdentidadIT;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.Totp;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Administradores: contraseña más TOTP, reautenticación para acciones sensibles y restablecimiento entre ellos (BE-25). */
class AdministradoresIT extends BaseIdentidadIT {

    @Autowired ServicioAdministradores administradores;
    @Autowired ServicioAutenticacion autenticacion;
    @Autowired ServicioSesiones sesiones;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE intento_ingreso, token_recuperacion, sesion, membresia_local, membresia, rol_permiso, rol, cuenta, "
                + "negocio_ref, local_ref, evento_salida, evento_procesado RESTART IDENTITY CASCADE").update();
    }

    private static String codigo(ServicioAdministradores.AdministradorNuevo a, long desfase) {
        return Totp.codigo(Totp.deBase32(a.secretoTotp()), Totp.paso(Instant.now()) + desfase);
    }

    private ErrorNegocio fallo(Runnable accion) {
        return (ErrorNegocio) org.assertj.core.api.Assertions.catchThrowable(accion::run);
    }

    @Test
    void elAdministradorNecesitaContrasenaYCodigo() {
        var a = administradores.crear("admin1@stockapp.ec", "Admin Uno");

        for (String codigo : new String[] {null, "000000", "abc"}) {
            assertThat(fallo(() -> autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), codigo, "ADMINISTRADOR", "1.1.1.1", "x")).codigo())
                    .as("código " + codigo).isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
        }
        assertThat(fallo(() -> autenticacion.iniciarSesion("admin1@stockapp.ec", "otra-clave-123", codigo(a, 0), "ADMINISTRADOR", "1.1.1.1", "x")).codigo())
                .isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);

        var login = autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), codigo(a, 0), "ADMINISTRADOR", "1.1.1.1", "x");
        assertThat(login.tipo()).isEqualTo("ADMINISTRADOR");
        assertThat(login.claveTemporal()).as("debe cambiarla al ingresar").isTrue();
        assertThat(login.terminosPendientes()).as("los administradores no aceptan los términos del negocio").isFalse();
    }

    @Test
    void unCodigoYaUsadoNoSirveDeNuevoPeroElSiguienteSi() {
        var a = administradores.crear("admin1@stockapp.ec", "Admin Uno");
        String c = codigo(a, 0);
        autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), c, "ADMINISTRADOR", "1.1.1.1", "x");

        assertThat(fallo(() -> autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), c, "ADMINISTRADOR", "1.1.1.1", "x")).codigo())
                .isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
        autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), codigo(a, 1), "ADMINISTRADOR", "1.1.1.1", "x");
    }

    @Test
    void elMismoErrorSinImportarQueFalle() {
        var a = administradores.crear("admin1@stockapp.ec", "Admin Uno");
        var sinCuenta = fallo(() -> autenticacion.iniciarSesion("nadie@stockapp.ec", "cualquiera-123", "123456", "ADMINISTRADOR", "1.1.1.1", "x"));
        var sinCodigo = fallo(() -> autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), "000000", "ADMINISTRADOR", "1.1.1.1", "x"));
        assertThat(sinCuenta.codigo()).isEqualTo(sinCodigo.codigo());
        assertThat(sinCuenta.getMessage()).isEqualTo(sinCodigo.getMessage());
    }

    @Test
    void cincoFallosBloqueanLaCuentaAunqueLaContrasenaSeaCorrecta() {
        var a = administradores.crear("admin1@stockapp.ec", "Admin Uno");
        for (int i = 0; i < 5; i++) {
            fallo(() -> autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), "000000", "ADMINISTRADOR", "1.1.1.1", "x"));
        }
        assertThat(fallo(() -> autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), codigo(a, 0), "ADMINISTRADOR", "1.1.1.1", "x")).codigo())
                .isEqualTo(CodigoError.CUENTA_BLOQUEADA);
    }

    @Test
    void unaCuentaDeAdministradorNoEntraPorLaPuertaDeNegocios() {
        var a = administradores.crear("admin1@stockapp.ec", "Admin Uno");
        assertThat(fallo(() -> autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), codigo(a, 0), "NEGOCIO", "1.1.1.1", "x")).codigo())
                .isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
    }

    @Test
    void elSecretoSeGuardaCifradoYLaBaseLoExige() {
        var a = administradores.crear("admin1@stockapp.ec", "Admin Uno");
        String guardado = jdbc.sql("SELECT totp_secreto FROM cuenta WHERE id = :id").param("id", a.cuentaId()).query(String.class).single();
        assertThat(guardado).doesNotContain(a.secretoTotp()).isNotEqualTo("pendiente");
        assertThat(a.uriTotp()).startsWith("otpauth://totp/").contains("secret=" + a.secretoTotp());

        assertThatThrownBy(() -> jdbc.sql("INSERT INTO cuenta (tipo, correo, nombre, hash_clave) VALUES ('ADMINISTRADOR', 'x@y.ec', 'X', 'h')").update())
                .as("un administrador sin TOTP no puede existir").isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO cuenta (tipo, correo, nombre, hash_clave, totp_secreto) VALUES ('NEGOCIO', 'z@y.ec', 'Z', 'h', 's')").update())
                .as("un negocio no lleva TOTP").isInstanceOf(RuntimeException.class);
    }

    @Test
    void reautenticarExigeContrasenaYCodigoNuevoYDuraCincoMinutos() {
        var a = administradores.crear("admin1@stockapp.ec", "Admin Uno");
        var login = autenticacion.iniciarSesion("admin1@stockapp.ec", a.claveTemporal(), codigo(a, 0), "ADMINISTRADOR", "1.1.1.1", "x");
        var intro = sesiones.introspeccionar(login.token());
        assertThat(intro.reautenticadaHasta()).isNull();

        assertThat(fallo(() -> autenticacion.reautenticar(intro.cuentaId(), intro.sesionId(), a.claveTemporal(), "000000", "1.1.1.1")).codigo())
                .isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
        assertThat(fallo(() -> autenticacion.reautenticar(intro.cuentaId(), intro.sesionId(), "otra-clave-123", codigo(a, 1), "1.1.1.1")).codigo())
                .isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
        assertThat(fallo(() -> autenticacion.reautenticar(intro.cuentaId(), intro.sesionId(), a.claveTemporal(), codigo(a, 0), "1.1.1.1")).codigo())
                .as("el código del ingreso ya se usó").isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);

        long hasta = autenticacion.reautenticar(intro.cuentaId(), intro.sesionId(), a.claveTemporal(), codigo(a, 1), "1.1.1.1");
        assertThat(hasta).isBetween(Instant.now().plusSeconds(290).getEpochSecond(), Instant.now().plusSeconds(310).getEpochSecond());
        assertThat(sesiones.introspeccionar(login.token()).reautenticadaHasta()).isEqualTo(hasta);
    }

    @Test
    void unaCuentaDeNegocioNoPuedeReautenticar() {
        jdbc.sql("INSERT INTO negocio_ref (negocio_id, estado, version_objeto) VALUES (1, 'ACTIVO', 1)").update();
        var cuenta = jdbc.sql("INSERT INTO cuenta (tipo, correo, nombre, hash_clave) VALUES ('NEGOCIO', 'n@t.ec', 'N', 'h') RETURNING id")
                .query(Long.class).single();
        assertThat(fallo(() -> autenticacion.reautenticar(cuenta, 1, "x", "123456", "1.1.1.1")).codigo()).isEqualTo(CodigoError.PERMISO_DENEGADO);
    }

    @Test
    void unoRestableceAlOtroPeroNuncaASiMismo() {
        var a1 = administradores.crear("admin1@stockapp.ec", "Admin Uno");
        var a2 = administradores.crear("admin2@stockapp.ec", "Admin Dos");
        var sesion2 = autenticacion.iniciarSesion("admin2@stockapp.ec", a2.claveTemporal(), codigo(a2, 0), "ADMINISTRADOR", "1.1.1.1", "x");

        assertThat(fallo(() -> administradores.restablecer(a1.cuentaId(), a1.cuentaId())).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> administradores.restablecer(999, a1.cuentaId())).codigo()).isEqualTo(CodigoError.NO_ENCONTRADO);

        var nuevo = administradores.restablecer(a2.cuentaId(), a1.cuentaId());

        assertThat(nuevo.claveTemporal()).isNotEqualTo(a2.claveTemporal());
        assertThat(nuevo.secretoTotp()).isNotEqualTo(a2.secretoTotp());
        assertThat(fallo(() -> sesiones.introspeccionar(sesion2.token())).codigo()).as("su sesión se cerró").isEqualTo(CodigoError.NO_AUTENTICADO);
        assertThat(fallo(() -> autenticacion.iniciarSesion("admin2@stockapp.ec", a2.claveTemporal(), codigo(a2, 1), "ADMINISTRADOR", "1.1.1.1", "x")).codigo())
                .as("ni la contraseña ni el secreto anteriores sirven").isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
        assertThat(autenticacion.iniciarSesion("admin2@stockapp.ec", nuevo.claveTemporal(), codigo(nuevo, 0), "ADMINISTRADOR", "1.1.1.1", "x").token())
                .isNotBlank();
    }

    @Test
    void lasAccionesDelAdministradorSeEmitenAlRegistroInalterable() {
        var a1 = administradores.crear("admin1@stockapp.ec", "Admin Uno");
        var a2 = administradores.crear("admin2@stockapp.ec", "Admin Dos");
        administradores.restablecer(a2.cuentaId(), a1.cuentaId());

        var eventos = jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'AccionAdminRegistrada' ORDER BY id").query(String.class).list();
        assertThat(eventos).hasSize(3);
        assertThat(eventos).anySatisfy(e -> assertThat(e).contains("ADMINISTRADOR_RESTABLECIDO").contains("\"adminCuentaId\": " + a1.cuentaId()));
        assertThat(String.join("", eventos)).doesNotContain(a1.claveTemporal()).doesNotContain(a2.secretoTotp());
    }
}
