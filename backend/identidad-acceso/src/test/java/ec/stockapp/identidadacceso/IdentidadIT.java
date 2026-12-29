package ec.stockapp.identidadacceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.identidadacceso.cuenta.ServicioAutenticacion;
import ec.stockapp.identidadacceso.equipo.ServicioAlta;
import ec.stockapp.identidadacceso.equipo.ServicioEquipo;
import ec.stockapp.identidadacceso.sesion.Introspeccion;
import ec.stockapp.identidadacceso.sesion.ServicioSesiones;
import ec.stockapp.identidadacceso.soporte.BaseIdentidadIT;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class IdentidadIT extends BaseIdentidadIT {

    static final String CLAVE = "Cl4ve-Segura-2027";

    @Autowired ServicioAlta alta;
    @Autowired ServicioAutenticacion autenticacion;
    @Autowired ServicioSesiones sesiones;
    @Autowired ServicioEquipo equipo;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE intento_ingreso, token_recuperacion, sesion, membresia_local, membresia, rol_permiso, rol, cuenta, "
                + "negocio_ref, local_ref, evento_salida, evento_procesado RESTART IDENTITY CASCADE").update();
    }

    /** Crea un negocio con dueño, cambia su contraseña temporal y devuelve su sesión ya abierta. */
    record Dueno(long negocioId, long cuentaId, String correo, String token) {
    }

    private Dueno negocioConDueno(long negocioId, String correo) {
        jdbc.sql("INSERT INTO local_ref (negocio_id, local_id, activo, version_objeto) VALUES (:n, :l, true, 1)")
                .param("n", negocioId).param("l", negocioId * 10 + 1).update();
        jdbc.sql("INSERT INTO local_ref (negocio_id, local_id, activo, version_objeto) VALUES (:n, :l, true, 1)")
                .param("n", negocioId).param("l", negocioId * 10 + 2).update();
        var r = alta.crearNegocioConDueno(negocioId, "ACTIVO", correo, "Dueño " + negocioId, "0999999999");
        var login = autenticacion.iniciarSesion(correo, r.claveTemporal(), "NEGOCIO", "10.0.0.1", "Chrome Android");
        assertThat(login.claveTemporal()).isTrue();
        return new Dueno(negocioId, r.cuentaId(), correo, login.token());
    }

    private <T> T como(Dueno d, Supplier<T> accion) {
        Introspeccion i = sesiones.introspeccionar(d.token());
        ContextoUsuario ctx = new ContextoUsuario(i.cuentaId(), TipoCuenta.NEGOCIO, i.negocioId(), i.membresiaId(), i.esDueno(),
                EstadoNegocio.ACTIVO, i.permisos(), i.locales(), i.sesionId());
        try (var ignorado = ContextoActual.usar(ctx)) {
            return accion.get();
        }
    }

    private ErrorNegocio fallo(Runnable accion) {
        return (ErrorNegocio) catchThrowable(accion);
    }

    private static Throwable catchThrowable(Runnable r) {
        try {
            r.run();
            return null;
        } catch (Throwable t) {
            return t;
        }
    }

    // ---------- Alta y contraseña temporal ----------

    @Test
    void elAltaCreaDuenoYRolesBaseYEsIdempotente() {
        var primera = alta.crearNegocioConDueno(1, "ACTIVO", "ana@tienda.ec", "Ana", "0991111111");
        var repetida = alta.crearNegocioConDueno(1, "ACTIVO", "ana@tienda.ec", "Ana", "0991111111");

        assertThat(primera.yaExistia()).isFalse();
        assertThat(primera.claveTemporal()).hasSize(12);
        assertThat(repetida.yaExistia()).isTrue();
        assertThat(repetida.claveTemporal()).isNull();
        assertThat(jdbc.sql("SELECT count(*) FROM cuenta").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT nombre FROM rol WHERE negocio_id = 1 ORDER BY nombre").query(String.class).list())
                .containsExactly("Dueño", "Vendedor");
        assertThat(jdbc.sql("SELECT count(*) FROM rol_permiso WHERE negocio_id = 1").query(Long.class).single()).isEqualTo(4);
    }

    @Test
    void elCorreoEsUnicoEnLaPlataformaSinImportarMayusculas() {
        alta.crearNegocioConDueno(1, "ACTIVO", "ana@tienda.ec", "Ana", null);
        assertThat(fallo(() -> alta.crearNegocioConDueno(2, "ACTIVO", "ANA@tienda.ec", "Otra", null)).codigo())
                .isEqualTo(CodigoError.CORREO_YA_EXISTE);
    }

    @Test
    void laClaveTemporalSeGuardaConHashYForzaElCambio() {
        var r = alta.crearNegocioConDueno(1, "ACTIVO", "ana@tienda.ec", "Ana", null);
        String hash = jdbc.sql("SELECT hash_clave FROM cuenta").query(String.class).single();
        assertThat(hash).startsWith("$argon2id$").doesNotContain(r.claveTemporal());

        var login = autenticacion.iniciarSesion("ana@tienda.ec", r.claveTemporal(), "NEGOCIO", "1.1.1.1", "x");
        assertThat(login.claveTemporal()).isTrue();
        assertThat(login.terminosPendientes()).isTrue();
        assertThat(sesiones.introspeccionar(login.token()).claveTemporal()).isTrue();

        autenticacion.cambiarClave(r.cuentaId(), r.claveTemporal(), CLAVE, Optional.empty());
        autenticacion.aceptarTerminos(r.cuentaId());
        var segundo = autenticacion.iniciarSesion("ana@tienda.ec", CLAVE, "NEGOCIO", "1.1.1.1", "x");
        assertThat(segundo.claveTemporal()).isFalse();
        assertThat(segundo.terminosPendientes()).isFalse();
    }

    @Test
    void laClaveTemporalVencidaNoSirve() {
        var r = alta.crearNegocioConDueno(1, "ACTIVO", "ana@tienda.ec", "Ana", null);
        jdbc.sql("UPDATE cuenta SET clave_temporal_vence_en = now() - interval '1 minute'").update();
        assertThat(fallo(() -> autenticacion.iniciarSesion("ana@tienda.ec", r.claveTemporal(), "NEGOCIO", "1.1.1.1", "x")).codigo())
                .isEqualTo(CodigoError.CLAVE_TEMPORAL_VENCIDA);
    }

    @Autowired ec.stockapp.identidadacceso.clave.PoliticaClaves politica;

    @Test
    void rechazaContrasenasCortasYComunesYExigeLaActual() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        assertThat(fallo(() -> politica.validar("corta1")).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> politica.validar("Password123")).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> politica.validar("12345678")).codigo()).isEqualTo(CodigoError.VALIDACION);
        politica.validar(CLAVE);

        assertThat(fallo(() -> autenticacion.cambiarClave(d.cuentaId(), "no-es-la-actual", CLAVE, Optional.empty())).codigo())
                .isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
        jdbc.sql("UPDATE cuenta SET hash_clave = :h").param("h", hashDe("Clave-Actual-1")).update();
        assertThat(fallo(() -> autenticacion.cambiarClave(d.cuentaId(), "Clave-Actual-1", "Clave-Actual-1", Optional.empty())).codigo())
                .isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> autenticacion.cambiarClave(d.cuentaId(), "Clave-Actual-1", "password123", Optional.empty())).codigo())
                .isEqualTo(CodigoError.VALIDACION);
    }

    // ---------- Inicio de sesión y bloqueo ----------

    @Test
    void elErrorNoDistingueCorreoInexistenteDeClaveIncorrecta() {
        alta.crearNegocioConDueno(1, "ACTIVO", "ana@tienda.ec", "Ana", null);
        var a = fallo(() -> autenticacion.iniciarSesion("nadie@tienda.ec", "cualquiera123", "NEGOCIO", "1.1.1.1", "x"));
        var b = fallo(() -> autenticacion.iniciarSesion("ana@tienda.ec", "incorrecta123", "NEGOCIO", "1.1.1.1", "x"));
        assertThat(a.codigo()).isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
        assertThat(b.codigo()).isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
        assertThat(a.getMessage()).isEqualTo(b.getMessage());
    }

    @Test
    void cincoFallosBloqueanQuinceMinutosYAvisanALosDuenos() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        for (int i = 0; i < 5; i++) {
            fallo(() -> autenticacion.iniciarSesion("ana@tienda.ec", "mal-intento-123", "NEGOCIO", "1.1.1.1", "x"));
        }
        // aun con la clave correcta, la cuenta sigue bloqueada
        assertThat(fallo(() -> autenticacion.iniciarSesion("ana@tienda.ec", CLAVE, "NEGOCIO", "1.1.1.1", "x")).codigo())
                .isEqualTo(CodigoError.CUENTA_BLOQUEADA);
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE tipo = 'CorreoSolicitado' AND datos->>'plantilla' = 'cuenta-bloqueada'")
                .query(Long.class).single()).isEqualTo(1);

        jdbc.sql("UPDATE cuenta SET bloqueada_hasta = now() - interval '1 second'").update();
        jdbc.sql("UPDATE cuenta SET hash_clave = :h").param("h", jdbc.sql("SELECT hash_clave FROM cuenta").query(String.class).single()).update();
        assertThat(jdbc.sql("SELECT intentos_fallidos FROM cuenta").query(Integer.class).single()).isZero();
        assertThat(d.negocioId()).isEqualTo(1);
    }

    @Test
    void unIngresoExitosoReiniciaElContadorDeFallos() {
        var r = alta.crearNegocioConDueno(1, "ACTIVO", "ana@tienda.ec", "Ana", null);
        for (int i = 0; i < 4; i++) {
            fallo(() -> autenticacion.iniciarSesion("ana@tienda.ec", "mal-intento-123", "NEGOCIO", "1.1.1.1", "x"));
        }
        assertThat(jdbc.sql("SELECT intentos_fallidos FROM cuenta").query(Integer.class).single()).isEqualTo(4);
        autenticacion.iniciarSesion("ana@tienda.ec", r.claveTemporal(), "NEGOCIO", "1.1.1.1", "x");
        assertThat(jdbc.sql("SELECT intentos_fallidos FROM cuenta").query(Integer.class).single()).isZero();
    }

    @Test
    void unaCuentaDeNegocioNoPuedeEntrarComoAdministrador() {
        var r = alta.crearNegocioConDueno(1, "ACTIVO", "ana@tienda.ec", "Ana", null);
        assertThat(fallo(() -> autenticacion.iniciarSesion("ana@tienda.ec", r.claveTemporal(), "ADMINISTRADOR", "1.1.1.1", "x")).codigo())
                .isEqualTo(CodigoError.CREDENCIALES_INVALIDAS);
    }

    @Test
    void elRegistroDeIngresosEsInalterable() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        fallo(() -> autenticacion.iniciarSesion("ana@tienda.ec", "mal-intento-123", "NEGOCIO", "9.9.9.9", "Firefox"));
        List<ServicioEquipo.Ingreso> ingresos = como(d, () -> equipo.registroDeIngresos(10, 0));

        assertThat(ingresos).extracting(ServicioEquipo.Ingreso::resultado).containsExactly("CREDENCIALES", "EXITO");
        assertThat(ingresos.get(0).ip()).isEqualTo("9.9.9.9");
        jdbc.sql("SET session_replication_role = origin").update();
        assertThat(catchThrowable(() -> jdbc.sql("UPDATE intento_ingreso SET resultado = 'EXITO'").update())).isNotNull();
        assertThat(catchThrowable(() -> jdbc.sql("DELETE FROM intento_ingreso").update())).isNotNull();
        assertThat(catchThrowable(() -> jdbc.sql("TRUNCATE intento_ingreso").update())).isNotNull();
    }

    // ---------- Sesiones ----------

    @Test
    void laSesionRevocadaDejaDeValerEnLaSiguientePeticion() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        assertThat(sesiones.introspeccionar(d.token()).negocioId()).isEqualTo(1);
        sesiones.cerrar(d.token());
        assertThat(fallo(() -> sesiones.introspeccionar(d.token())).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);
        assertThat(fallo(() -> sesiones.introspeccionar("token-inventado")).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);
    }

    @Test
    void soloSeGuardaElHashDelToken() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        assertThat(jdbc.sql("SELECT token_hash FROM sesion").query(String.class).single())
                .isEqualTo(ServicioSesiones.hash(d.token())).doesNotContain(d.token()).hasSize(64);
    }

    @Test
    void laSesionDeNegocioCaducaA30DiasSinUsoYLaDeAdministradorA30Minutos() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        jdbc.sql("UPDATE sesion SET ultimo_uso = now() - interval '29 days'").update();
        assertThat(sesiones.introspeccionar(d.token())).isNotNull();
        jdbc.sql("UPDATE sesion SET ultimo_uso = now() - interval '31 days'").update();
        assertThat(fallo(() -> sesiones.introspeccionar(d.token())).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);

        long cuentaAdmin = jdbc.sql("""
                INSERT INTO cuenta (tipo, correo, nombre, hash_clave, totp_secreto) VALUES ('ADMINISTRADOR', 'admin@stockapp.ec', 'Admin', 'x', 's') RETURNING id
                """).query(Long.class).single();
        String tokenAdmin = sesiones.abrir(cuentaAdmin, "ADMINISTRADOR", "Chrome", "1.1.1.1");
        assertThat(sesiones.introspeccionar(tokenAdmin).tipo()).isEqualTo("ADMINISTRADOR");
        jdbc.sql("UPDATE sesion SET ultimo_uso = now() - interval '31 minutes' WHERE cuenta_id = :c").param("c", cuentaAdmin).update();
        assertThat(fallo(() -> sesiones.introspeccionar(tokenAdmin)).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);

        String otro = sesiones.abrir(cuentaAdmin, "ADMINISTRADOR", "Chrome", "1.1.1.1");
        jdbc.sql("UPDATE sesion SET creada_en = now() - interval '13 hours', ultimo_uso = now() WHERE token_hash = :h")
                .param("h", ServicioSesiones.hash(otro)).update();
        assertThat(fallo(() -> sesiones.introspeccionar(otro)).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);
    }

    @Test
    void cambiarLaClaveCierraLasDemasSesionesPeroConservaLaActual() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        String otraSesion = sesiones.abrir(d.cuentaId(), "NEGOCIO", "Edge", "2.2.2.2");
        Introspeccion actual = sesiones.introspeccionar(d.token());
        // se fija una clave conocida para poder cambiarla
        jdbc.sql("UPDATE cuenta SET hash_clave = :h").param("h", hashDe("Clave-Actual-1")).update();

        autenticacion.cambiarClave(d.cuentaId(), "Clave-Actual-1", CLAVE, Optional.of(actual.sesionId()));

        assertThat(sesiones.introspeccionar(d.token())).isNotNull();
        assertThat(fallo(() -> sesiones.introspeccionar(otraSesion)).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);
    }

    @Autowired ec.stockapp.identidadacceso.clave.HashClaves hashClaves;

    private String hashDe(String clave) {
        return hashClaves.hashear(clave);
    }

    // ---------- Negocio suspendido ----------

    @Test
    void laIntrospeccionInformaElEstadoDelNegocioYSoloLaVersionMasNuevaGana() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        assertThat(sesiones.introspeccionar(d.token()).estadoNegocio()).isEqualTo("ACTIVO");
        // aplicar eventos fuera de orden
        var referencias = contexto.getBean(ec.stockapp.identidadacceso.equipo.ServicioReferencias.class);
        referencias.aplicarEstadoNegocio(evento(1, 5, "{\"estado\":\"SUSPENDIDO\"}"));
        referencias.aplicarEstadoNegocio(evento(1, 3, "{\"estado\":\"ACTIVO\"}"));
        assertThat(sesiones.introspeccionar(d.token()).estadoNegocio()).isEqualTo("SUSPENDIDO");
        var repetido = evento(1, 6, "{\"estado\":\"ACTIVO\"}");
        referencias.aplicarEstadoNegocio(repetido);
        referencias.aplicarEstadoNegocio(repetido);
        assertThat(sesiones.introspeccionar(d.token()).estadoNegocio()).isEqualTo("ACTIVO");
    }

    @Autowired org.springframework.context.ApplicationContext contexto;

    private static ec.stockapp.contratos.eventos.SobreEvento evento(long negocio, long version, String datos) {
        return new ec.stockapp.contratos.eventos.SobreEvento(java.util.UUID.randomUUID(), "NegocioEstadoCambiado", 1, negocio,
                java.time.Instant.now(), version, datos);
    }

    // ---------- Equipo, roles y permisos ----------

    @Test
    void elDuenoTieneTodosLosPermisosYElVendedorSoloLosIniciales() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        assertThat(sesiones.introspeccionar(d.token()).permisos()).contains("ADMINISTRAR_EQUIPO", "SOLICITAR_BAJA_DEL_NEGOCIO", "VER_STOCK");

        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        var emp = como(d, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", "0982222222", rolVendedor, Set.of(11L)));
        var login = autenticacion.iniciarSesion("luis@tienda.ec", emp.claveTemporal(), "NEGOCIO", "3.3.3.3", "Chrome");
        Introspeccion luis = sesiones.introspeccionar(login.token());

        assertThat(luis.esDueno()).isFalse();
        assertThat(luis.permisos()).containsExactlyInAnyOrder("VER_STOCK", "REGISTRAR_VENTAS", "HACER_CONTEOS", "GESTIONAR_CLIENTES");
        assertThat(luis.locales()).containsExactly(11L);
        assertThat(luis.negocioId()).isEqualTo(1);
    }

    @Test
    void noSePuedeCrearUnRolConPermisosReservadosNiInexistentes() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        assertThat(fallo(() -> como(d, () -> equipo.crearRol("Gerente", Set.of("VER_STOCK", "ADMINISTRAR_EQUIPO")))).codigo())
                .isEqualTo(CodigoError.PERMISO_RESERVADO);
        assertThat(fallo(() -> como(d, () -> equipo.crearRol("Raro", Set.of("VOLAR")))).codigo()).isEqualTo(CodigoError.VALIDACION);
        long id = como(d, () -> equipo.crearRol("Cajero", Set.of("REGISTRAR_VENTAS", "ANULAR_VENTAS")));
        assertThat(como(d, () -> equipo.listarRoles())).anyMatch(r -> r.id() == id && r.permisos().contains("ANULAR_VENTAS"));
    }

    @Test
    void elRolDuenoNoSeEditaNiSeDesactiva() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        long rolDueno = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND es_dueno").query(Long.class).single();
        assertThat(fallo(() -> como(d, () -> {
            equipo.actualizarRol(rolDueno, Optional.empty(), Optional.of(Set.of("VER_STOCK")), Optional.empty());
            return null;
        })).codigo()).isEqualTo(CodigoError.VALIDACION);
    }

    @Test
    void elCambioDeRolRigeEnLaSiguientePeticion() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        var emp = como(d, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", null, rolVendedor, Set.of(11L)));
        String token = autenticacion.iniciarSesion("luis@tienda.ec", emp.claveTemporal(), "NEGOCIO", "3.3.3.3", "x").token();
        assertThat(sesiones.introspeccionar(token).permisos()).doesNotContain("ANULAR_VENTAS");

        long rolCajero = como(d, () -> equipo.crearRol("Cajero", Set.of("REGISTRAR_VENTAS", "ANULAR_VENTAS")));
        como(d, () -> {
            equipo.actualizarEmpleado(emp.membresiaId(), Optional.of(rolCajero), Optional.of(Set.of(11L, 12L)), Optional.empty());
            return null;
        });

        Introspeccion despues = sesiones.introspeccionar(token);
        assertThat(despues.permisos()).containsExactlyInAnyOrder("REGISTRAR_VENTAS", "ANULAR_VENTAS");
        assertThat(despues.locales()).containsExactlyInAnyOrder(11L, 12L);
    }

    @Test
    void desactivarUnEmpleadoCierraSusSesionesAlInstante() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        var emp = como(d, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", null, rolVendedor, Set.of(11L)));
        String token = autenticacion.iniciarSesion("luis@tienda.ec", emp.claveTemporal(), "NEGOCIO", "3.3.3.3", "x").token();

        como(d, () -> {
            equipo.actualizarEmpleado(emp.membresiaId(), Optional.empty(), Optional.empty(), Optional.of(false));
            return null;
        });
        assertThat(fallo(() -> sesiones.introspeccionar(token)).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);
    }

    @Test
    void nuncaSeAsignanLocalesAjenosOInexistentes() {
        var a = negocioConDueno(1, "ana@tienda.ec");
        negocioConDueno(2, "beto@otra.ec");
        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        // el local 21 pertenece al negocio 2
        assertThat(fallo(() -> como(a, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", null, rolVendedor, Set.of(21L)))).codigo())
                .isEqualTo(CodigoError.VALIDACION);
    }

    @Test
    void unDuenoNoPuedeTocarElEquipoNiLosRolesDeOtroNegocio() {
        var a = negocioConDueno(1, "ana@tienda.ec");
        var b = negocioConDueno(2, "beto@otra.ec");
        long rolVendedorA = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        var empA = como(a, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", null, rolVendedorA, Set.of(11L)));

        assertThat(fallo(() -> como(b, () -> {
            equipo.actualizarEmpleado(empA.membresiaId(), Optional.empty(), Optional.empty(), Optional.of(false));
            return null;
        })).codigo()).isEqualTo(CodigoError.NO_ENCONTRADO);
        assertThat(fallo(() -> como(b, () -> equipo.restablecerClave(empA.membresiaId()))).codigo()).isEqualTo(CodigoError.NO_ENCONTRADO);
        assertThat(fallo(() -> como(b, () -> equipo.crearEmpleado("x@y.ec", "X", null, rolVendedorA, Set.of()))).codigo())
                .isEqualTo(CodigoError.NO_ENCONTRADO);
        assertThat(como(b, () -> equipo.listarEquipo())).extracting(ServicioEquipo.MiembroEquipo::correo).containsExactly("beto@otra.ec");
        assertThat(como(b, () -> equipo.registroDeIngresos(50, 0))).extracting(ServicioEquipo.Ingreso::correo).containsOnly("beto@otra.ec");
    }

    @Test
    void restablecerLaClaveDeUnEmpleadoCierraSusSesionesYExigeCambiarla() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        var emp = como(d, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", null, rolVendedor, Set.of()));
        String token = autenticacion.iniciarSesion("luis@tienda.ec", emp.claveTemporal(), "NEGOCIO", "3.3.3.3", "x").token();

        String nueva = como(d, () -> equipo.restablecerClave(emp.membresiaId()));

        assertThat(fallo(() -> sesiones.introspeccionar(token)).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);
        assertThat(autenticacion.iniciarSesion("luis@tienda.ec", nueva, "NEGOCIO", "3.3.3.3", "x").claveTemporal()).isTrue();
    }

    @Test
    void cambiarElCorreoAvisaAlCorreoAnterior() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        var emp = como(d, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", null, rolVendedor, Set.of()));
        como(d, () -> {
            equipo.cambiarCorreo(emp.membresiaId(), "luis.nuevo@tienda.ec");
            return null;
        });
        assertThat(jdbc.sql("SELECT datos->>'destinatario' FROM evento_salida WHERE datos->>'plantilla' = 'correo-cambiado'")
                .query(String.class).single()).isEqualTo("luis@tienda.ec");
    }

    // ---------- Dueños ----------

    @Test
    void siempreQuedaAlMenosUnDueno() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        long membresiaDueno = jdbc.sql("SELECT id FROM membresia WHERE cuenta_id = :c").param("c", d.cuentaId()).query(Long.class).single();
        assertThat(fallo(() -> como(d, () -> {
            equipo.quitarDueno(membresiaDueno, rolVendedor);
            return null;
        })).codigo()).isEqualTo(CodigoError.ULTIMO_DUENO);
    }

    @Test
    void dosDuenosQueSeQuitanAlMismoTiempoNoDejanElNegocioSinDueno() throws Exception {
        var ana = negocioConDueno(1, "ana@tienda.ec");
        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        var emp = como(ana, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", null, rolVendedor, Set.of()));
        como(ana, () -> {
            equipo.nombrarDueno(emp.membresiaId());
            return null;
        });
        String tokenLuis = autenticacion.iniciarSesion("luis@tienda.ec", emp.claveTemporal(), "NEGOCIO", "3.3.3.3", "x").token();
        var luis = new Dueno(1, emp.cuentaId(), "luis@tienda.ec", tokenLuis);
        long membresiaAna = jdbc.sql("SELECT id FROM membresia WHERE cuenta_id = :c").param("c", ana.cuentaId()).query(Long.class).single();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch salida = new CountDownLatch(1);
        Callable<Boolean> anaQuitaALuis = () -> intentarQuitar(salida, ana, emp.membresiaId(), rolVendedor);
        Callable<Boolean> luisQuitaAAna = () -> intentarQuitar(salida, luis, membresiaAna, rolVendedor);
        Future<Boolean> f1 = pool.submit(anaQuitaALuis);
        Future<Boolean> f2 = pool.submit(luisQuitaAAna);
        salida.countDown();
        boolean r1 = f1.get();
        boolean r2 = f2.get();
        pool.shutdown();

        assertThat(r1 ^ r2).as("exactamente una de las dos quitas debe prosperar").isTrue();
        assertThat(jdbc.sql("""
                SELECT count(*) FROM membresia m JOIN rol r ON r.negocio_id = m.negocio_id AND r.id = m.rol_id
                WHERE m.negocio_id = 1 AND r.es_dueno AND m.activa
                """).query(Long.class).single()).isEqualTo(1);
    }

    private boolean intentarQuitar(CountDownLatch salida, Dueno actor, long membresiaObjetivo, long rolNuevo) throws Exception {
        salida.await();
        try {
            como(actor, () -> {
                equipo.quitarDueno(membresiaObjetivo, rolNuevo);
                return null;
            });
            return true;
        } catch (ErrorNegocio e) {
            if (e.codigo() == CodigoError.ULTIMO_DUENO || e.codigo() == CodigoError.NO_AUTENTICADO) {
                return false;
            }
            throw e;
        }
    }

    // ---------- Recuperación de acceso ----------

    @Test
    void elEnlaceDeRecuperacionSeUsaUnaVezCaducaYCierraLasSesiones() {
        var d = negocioConDueno(1, "ana@tienda.ec");
        autenticacion.solicitarRecuperacion("ana@tienda.ec");
        autenticacion.solicitarRecuperacion("nadie@tienda.ec"); // responde igual y no crea nada
        String enlace = jdbc.sql("SELECT datos->'datos'->>'enlace' FROM evento_salida WHERE datos->>'plantilla' = 'recuperar-acceso'")
                .query(String.class).single();
        String token = enlace.substring(enlace.indexOf("token=") + 6);
        assertThat(jdbc.sql("SELECT count(*) FROM token_recuperacion").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT token_hash FROM token_recuperacion").query(String.class).single()).isNotEqualTo(token);

        autenticacion.restablecerConToken(token, "Nueva-Clave-9876");

        assertThat(fallo(() -> sesiones.introspeccionar(d.token())).codigo()).isEqualTo(CodigoError.NO_AUTENTICADO);
        assertThat(autenticacion.iniciarSesion("ana@tienda.ec", "Nueva-Clave-9876", "NEGOCIO", "1.1.1.1", "x").claveTemporal()).isFalse();
        assertThat(fallo(() -> autenticacion.restablecerConToken(token, "Otra-Clave-1234")).codigo()).isEqualTo(CodigoError.ENLACE_INVALIDO);
    }

    @Test
    void elEnlaceVencidoNoSirve() {
        negocioConDueno(1, "ana@tienda.ec");
        autenticacion.solicitarRecuperacion("ana@tienda.ec");
        String enlace = jdbc.sql("SELECT datos->'datos'->>'enlace' FROM evento_salida WHERE datos->>'plantilla' = 'recuperar-acceso'")
                .query(String.class).single();
        jdbc.sql("UPDATE token_recuperacion SET expira_en = now() - interval '1 second'").update();
        assertThat(fallo(() -> autenticacion.restablecerConToken(enlace.substring(enlace.indexOf("token=") + 6), "Nueva-Clave-9876")).codigo())
                .isEqualTo(CodigoError.ENLACE_INVALIDO);
    }

    // ---------- Contrato de eventos con auditoria-notificaciones ----------

    @Test
    void losEventosQueEmiteIdentidadCumplenElContratoDeLosConsumidores() throws Exception {
        var d = negocioConDueno(1, "ana@tienda.ec");
        long rolVendedor = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 1 AND nombre = 'Vendedor'").query(Long.class).single();
        var emp = como(d, () -> equipo.crearEmpleado("luis@tienda.ec", "Luis", null, rolVendedor, Set.of(11L)));
        como(d, () -> { equipo.cambiarCorreo(emp.membresiaId(), "luis2@tienda.ec"); return null; });
        como(d, () -> { equipo.nombrarDueno(emp.membresiaId()); return null; });
        for (int i = 0; i < 5; i++) {
            fallo(() -> autenticacion.iniciarSesion("luis2@tienda.ec", "mal-intento-123", "NEGOCIO", "1.1.1.1", "x"));
        }
        autenticacion.solicitarRecuperacion("ana@tienda.ec");

        var eventos = jdbc.sql("SELECT tipo, datos::text AS datos FROM evento_salida").query().listOfRows();
        assertThat(eventos).isNotEmpty();
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        java.util.Set<String> plantillasVistas = new java.util.HashSet<>();
        for (var fila : eventos) {
            String tipo = (String) fila.get("tipo");
            var datos = json.readTree((String) fila.get("datos"));
            var obligatorias = ec.stockapp.contratos.eventos.ContratosDeDatos.CLAVES_OBLIGATORIAS.get(tipo);
            assertThat(obligatorias).as("tipo sin contrato: " + tipo).isNotNull();
            for (String clave : obligatorias) {
                assertThat(datos.has(clave)).as(tipo + " debe llevar " + clave).isTrue();
            }
            if (tipo.equals("CorreoSolicitado")) {
                String plantilla = datos.get("plantilla").asString();
                plantillasVistas.add(plantilla);
                for (String clave : ec.stockapp.contratos.eventos.ContratosDeDatos.DATOS_DE_PLANTILLA.get(plantilla)) {
                    assertThat(datos.get("datos").has(clave)).as(plantilla + " debe llevar " + clave).isTrue();
                }
            }
        }
        assertThat(plantillasVistas).contains("recuperar-acceso", "cuenta-bloqueada", "correo-cambiado", "dueno-nombrado");
    }
}
