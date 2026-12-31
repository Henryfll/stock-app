package ec.stockapp.identidadacceso;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.identidadacceso.equipo.ServicioAlta;
import ec.stockapp.identidadacceso.soporte.BaseIdentidadIT;
import ec.stockapp.kernel.seguridad.EmisorTokenInterno;
import ec.stockapp.kernel.seguridad.EmisorTokenServicio;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

/** Las dos puertas del servicio: rutas de usuario con token interno y rutas internas con token de servicio. */
class AccesoHttpIT extends BaseIdentidadIT {

    @Value("${local.server.port}") int puerto;
    @Autowired JdbcClient jdbc;
    @Autowired ServicioAlta alta;
    @Autowired ec.stockapp.identidadacceso.sesion.ServicioSesiones sesiones;

    final EmisorTokenInterno usuarios = new EmisorTokenInterno(clavePrivada(), Clock.systemUTC(), Duration.ofSeconds(45), "gateway");
    final EmisorTokenServicio servicios = new EmisorTokenServicio("gateway", clavePrivada(), Clock.systemUTC(), Duration.ofMinutes(2));

    RestClient http() {
        return RestClient.builder().baseUrl("http://localhost:" + puerto).build();
    }

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE sesion, membresia_local, membresia, rol_permiso, rol, cuenta, negocio_ref, local_ref, evento_salida CASCADE").update();
    }

    private int estado(String metodo, String ruta, String cabecera, String valor, Object cuerpo) {
        var peticion = http().method(org.springframework.http.HttpMethod.valueOf(metodo)).uri(ruta).contentType(MediaType.APPLICATION_JSON);
        if (cabecera != null) {
            peticion = peticion.header(cabecera, valor);
        }
        if (cuerpo != null) {
            peticion = peticion.body(cuerpo);
        }
        return peticion.exchange((req, res) -> res.getStatusCode().value());
    }

    private String tokenUsuario(Set<String> permisos, EstadoNegocio estado) {
        return usuarios.emitir(new ContextoUsuario(1, TipoCuenta.NEGOCIO, 1L, 1L, false, estado, permisos, Set.of(), 1L));
    }

    @Test
    void lasRutasDeUsuarioExigenTokenInternoValido() {
        assertThat(estado("GET", "/api/v1/equipo", null, null, null)).isEqualTo(401);
        assertThat(estado("GET", "/api/v1/equipo", "X-Token-Interno", "basura", null)).isEqualTo(401);
        // un token de servicio no sirve como token de usuario
        assertThat(estado("GET", "/api/v1/equipo", "X-Token-Interno", servicios.emitir("identidad", List.of("*")), null)).isEqualTo(401);
    }

    @Test
    void sinElPermisoReservadoNoSeAccedeAlEquipoAunqueElTokenSeaValido() {
        String vendedor = tokenUsuario(Set.of("VER_STOCK", "REGISTRAR_VENTAS"), EstadoNegocio.ACTIVO);
        assertThat(estado("GET", "/api/v1/equipo", "X-Token-Interno", vendedor, null)).isEqualTo(403);
        assertThat(estado("GET", "/api/v1/roles", "X-Token-Interno", vendedor, null)).isEqualTo(403);
        assertThat(estado("GET", "/api/v1/ingresos", "X-Token-Interno", vendedor, null)).isEqualTo(403);
        assertThat(estado("POST", "/api/v1/duenos/1", "X-Token-Interno", vendedor, null)).isEqualTo(403);
    }

    @Test
    void conElPermisoSePuedeLeerElEquipo() {
        String dueno = tokenUsuario(Set.of("ADMINISTRAR_EQUIPO"), EstadoNegocio.ACTIVO);
        assertThat(estado("GET", "/api/v1/equipo", "X-Token-Interno", dueno, null)).isEqualTo(200);
    }

    @Test
    void unNegocioSuspendidoNoOperaAunqueElTokenSeaValido() {
        String suspendido = tokenUsuario(Set.of("ADMINISTRAR_EQUIPO"), EstadoNegocio.SUSPENDIDO);
        assertThat(estado("GET", "/api/v1/equipo", "X-Token-Interno", suspendido, null)).isEqualTo(403);
    }

    @Test
    void lasRutasInternasSoloAceptanTokenDeServicioConLaOperacion() {
        var cuerpo = new java.util.LinkedHashMap<String, Object>();
        cuerpo.put("token", "abc");
        assertThat(estado("POST", "/internal/sesiones/introspeccion", null, null, cuerpo)).isEqualTo(401);
        assertThat(estado("POST", "/internal/sesiones/introspeccion", "X-Token-Servicio",
                tokenUsuario(Set.of(), EstadoNegocio.ACTIVO), cuerpo)).isEqualTo(401);
        assertThat(estado("POST", "/internal/sesiones/introspeccion", "X-Token-Servicio",
                servicios.emitir("plataforma", List.of("introspeccion")), cuerpo)).isEqualTo(401);
        // la operación no está en la lista del token
        assertThat(estado("POST", "/internal/sesiones/introspeccion", "X-Token-Servicio",
                servicios.emitir("identidad", List.of("login")), cuerpo)).isEqualTo(403);
        // token correcto, sesión inexistente: llega al servicio y responde 401 de negocio
        assertThat(estado("POST", "/internal/sesiones/introspeccion", "X-Token-Servicio",
                servicios.emitir("identidad", List.of("introspeccion")), cuerpo)).isEqualTo(401);
    }

    @Test
    void elReemplazoDeDuenoCambiaLaCuentaCierraSesionesAvisaYNoDejaRastroDeClaves() {
        String alta = servicios.emitir("identidad", List.of("alta"));
        long cuenta5 = 0;
        for (var datos : List.of(java.util.Map.of("negocioId", 5, "correo", "viejo@tienda.ec", "nombre", "Dueño Viejo"), java.util.Map.of("negocioId", 6, "correo", "otro@negocio.ec", "nombre", "Otro"))) {
            var cuerpo = new java.util.HashMap<String, Object>(datos);
            cuerpo.put("estado", "ACTIVO");
            var r = http().post().uri("/internal/altas").header("X-Token-Servicio", alta).contentType(MediaType.APPLICATION_JSON).body(cuerpo).retrieve().body(java.util.Map.class);
            if (datos.get("negocioId").equals(5)) {
                cuenta5 = ((Number) r.get("cuentaId")).longValue();
            }
        }
        // un segundo dueño en el negocio 5, para comprobar el aviso
        long rolDueno = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 5 AND es_dueno").query(Long.class).single();
        long otra = jdbc.sql("INSERT INTO cuenta (tipo, correo, nombre, hash_clave) VALUES ('NEGOCIO', 'socio@tienda.ec', 'Socio', 'x') RETURNING id").query(Long.class).single();
        jdbc.sql("INSERT INTO membresia (negocio_id, cuenta_id, rol_id) VALUES (5, :c, :r)").param("c", otra).param("r", rolDueno).update();
        String sesionVieja = sesiones.abrir(cuenta5, "NEGOCIO", "tel", "1.1.1.1");
        assertThat(sesiones.introspeccionar(sesionVieja)).isNotNull();

        String token = servicios.emitir("identidad", List.of("duenos"));
        var lista = http().post().uri("/internal/duenos/listar").header("X-Token-Servicio", token).contentType(MediaType.APPLICATION_JSON).body(java.util.Map.of("negocioId", 5))
                .retrieve().body(java.util.List.class);
        assertThat(lista).hasSize(2);
        long membresia = jdbc.sql("SELECT id FROM membresia WHERE cuenta_id = :c").param("c", cuenta5).query(Long.class).single();

        var cuerpo = java.util.Map.of("adminCuentaId", 1, "negocioId", 5, "membresiaId", membresia, "nombre", "Dueña Nueva", "correo", "nueva@tienda.ec");
        var r = http().post().uri("/internal/duenos/reemplazo").header("X-Token-Servicio", token).contentType(MediaType.APPLICATION_JSON).body(cuerpo).retrieve().body(java.util.Map.class);
        assertThat((String) r.get("claveTemporal")).hasSize(12);
        assertThat(r.get("diasDeVigencia")).isEqualTo(7);
        var fila = jdbc.sql("SELECT nombre, correo, clave_temporal, terminos_version, hash_clave FROM cuenta WHERE id = :c").param("c", cuenta5).query().singleRow();
        assertThat(fila.get("nombre")).isEqualTo("Dueña Nueva");
        assertThat(fila.get("correo")).isEqualTo("nueva@tienda.ec");
        assertThat(fila.get("clave_temporal")).isEqualTo(true);
        assertThat(fila.get("terminos_version")).as("el nuevo dueño acepta los términos").isNull();
        assertThat((String) fila.get("hash_clave")).doesNotContain((String) r.get("claveTemporal"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sesiones.introspeccionar(sesionVieja)).as("el dueño anterior pierde el acceso al instante").isInstanceOf(ec.stockapp.kernel.errores.ErrorNegocio.class);

        var correos = jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'CorreoSolicitado'").query(String.class).list();
        assertThat(correos).anyMatch(c -> c.contains("dueno-reemplazado") && c.contains("socio@tienda.ec") && c.contains("Dueña Nueva"));
        assertThat(correos).anyMatch(c -> c.contains("correo-cambiado") && c.contains("viejo@tienda.ec"));
        assertThat(correos).noneMatch(c -> c.contains(r.get("claveTemporal").toString()));
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE tipo = 'AccionAdminRegistrada'").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'AccionAdminRegistrada'").query(String.class).single()).doesNotContain(r.get("claveTemporal").toString());

        // errores: otro negocio, correo repetido, dato inválido, token sin la operación
        var ajeno = java.util.Map.of("adminCuentaId", 1, "negocioId", 6, "membresiaId", membresia, "nombre", "X", "correo", "z@z.ec");
        assertThat(estado("POST", "/internal/duenos/reemplazo", "X-Token-Servicio", token, ajeno)).as("la membresía es de otro negocio").isEqualTo(404);
        var repetido = java.util.Map.of("adminCuentaId", 1, "negocioId", 5, "membresiaId", membresia, "nombre", "Y", "correo", "SOCIO@tienda.ec");
        assertThat(estado("POST", "/internal/duenos/reemplazo", "X-Token-Servicio", token, repetido)).isEqualTo(409);
        assertThat(jdbc.sql("SELECT correo FROM cuenta WHERE id = :c").param("c", cuenta5).query(String.class).single()).as("el rechazo no cambia nada").isEqualTo("nueva@tienda.ec");
        var malo = java.util.Map.of("adminCuentaId", 1, "negocioId", 5, "membresiaId", membresia, "nombre", "Y", "correo", "no-es-correo");
        assertThat(estado("POST", "/internal/duenos/reemplazo", "X-Token-Servicio", token, malo)).isEqualTo(400);
        assertThat(estado("POST", "/internal/duenos/reemplazo", "X-Token-Servicio", servicios.emitir("identidad", List.of("alta")), cuerpo)).isEqualTo(403);
        assertThat(estado("POST", "/internal/duenos/reemplazo", null, null, cuerpo)).isEqualTo(401);
    }

    @Test
    void laRecuperacionPorSoporteDaClaveTemporalCierraSesionesYAvisaSiEsDueno() {
        String alta = servicios.emitir("identidad", List.of("alta"));
        var cuerpoAlta = new java.util.HashMap<String, Object>(java.util.Map.of("negocioId", 7, "correo", "d7@t.ec", "nombre", "Dueño Siete", "estado", "ACTIVO"));
        long cuentaDueno = ((Number) http().post().uri("/internal/altas").header("X-Token-Servicio", alta).contentType(MediaType.APPLICATION_JSON).body(cuerpoAlta).retrieve().body(java.util.Map.class).get("cuentaId")).longValue();
        long rolDueno = jdbc.sql("SELECT id FROM rol WHERE negocio_id = 7 AND es_dueno").query(Long.class).single();
        long socio = jdbc.sql("INSERT INTO cuenta (tipo, correo, nombre, hash_clave) VALUES ('NEGOCIO', 'socio7@t.ec', 'Socio', 'x') RETURNING id").query(Long.class).single();
        jdbc.sql("INSERT INTO membresia (negocio_id, cuenta_id, rol_id) VALUES (7, :c, :r)").param("c", socio).param("r", rolDueno).update();
        long membresiaSocio = jdbc.sql("SELECT id FROM membresia WHERE cuenta_id = :c").param("c", socio).query(Long.class).single();
        String sesion = sesiones.abrir(socio, "NEGOCIO", "tel", "1.1.1.1");
        jdbc.sql("UPDATE cuenta SET intentos_fallidos = 5, bloqueada_hasta = now() + interval '1 hour' WHERE id = :c").param("c", socio).update();
        String token = servicios.emitir("identidad", List.of("duenos"));
        var lista = http().post().uri("/internal/miembros/listar").header("X-Token-Servicio", token).contentType(MediaType.APPLICATION_JSON).body(java.util.Map.of("negocioId", 7)).retrieve().body(java.util.List.class);
        assertThat(lista).hasSize(2);
        var cuerpo = java.util.Map.of("adminCuentaId", 1, "negocioId", 7, "membresiaId", membresiaSocio, "correoNuevo", "socio7-nuevo@t.ec");
        var r = http().post().uri("/internal/miembros/recuperacion").header("X-Token-Servicio", token).contentType(MediaType.APPLICATION_JSON).body(cuerpo).retrieve().body(java.util.Map.class);
        assertThat((String) r.get("claveTemporal")).hasSize(12);
        var fila = jdbc.sql("SELECT correo, clave_temporal, intentos_fallidos, bloqueada_hasta FROM cuenta WHERE id = :c").param("c", socio).query().singleRow();
        assertThat(fila.get("correo")).isEqualTo("socio7-nuevo@t.ec");
        assertThat(fila.get("clave_temporal")).isEqualTo(true);
        assertThat(fila.get("intentos_fallidos")).isEqualTo(0);
        assertThat(fila.get("bloqueada_hasta")).isNull();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sesiones.introspeccionar(sesion)).isInstanceOf(ec.stockapp.kernel.errores.ErrorNegocio.class);
        var correos = jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'CorreoSolicitado'").query(String.class).list();
        assertThat(correos).anyMatch(c -> c.contains("acceso-recuperado-soporte") && c.contains("d7@t.ec"));
        assertThat(correos).anyMatch(c -> c.contains("correo-cambiado") && c.contains("socio7@t.ec"));
        assertThat(correos).noneMatch(c -> c.contains(r.get("claveTemporal").toString()));
        assertThat(jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'AccionAdminRegistrada'").query(String.class).list()).noneMatch(c -> c.contains(r.get("claveTemporal").toString()));
        var ajeno = java.util.Map.of("adminCuentaId", 1, "negocioId", 99, "membresiaId", membresiaSocio);
        assertThat(estado("POST", "/internal/miembros/recuperacion", "X-Token-Servicio", token, ajeno)).isEqualTo(404);
        var repetido = java.util.Map.of("adminCuentaId", 1, "negocioId", 7, "membresiaId", membresiaSocio, "correoNuevo", "D7@t.ec");
        assertThat(estado("POST", "/internal/miembros/recuperacion", "X-Token-Servicio", token, repetido)).isEqualTo(409);
        assertThat(estado("POST", "/internal/miembros/recuperacion", "X-Token-Servicio", servicios.emitir("identidad", List.of("alta")), cuerpo)).isEqualTo(403);
    }

    @Test
    void laExportacionEntregaSoloElEquipoDelNegocioPedidoYNuncaClaves() throws Exception {
        String alta = servicios.emitir("identidad", List.of("alta"));
        for (var datos : List.of(java.util.Map.of("negocioId", 5, "correo", "ana@tienda.ec", "nombre", "Ana"), java.util.Map.of("negocioId", 6, "correo", "otro@negocio.ec", "nombre", "Otro"))) {
            var cuerpo = new java.util.HashMap<String, Object>(datos);
            cuerpo.put("estado", "ACTIVO");
            http().post().uri("/internal/altas").header("X-Token-Servicio", alta).contentType(MediaType.APPLICATION_JSON).body(cuerpo).retrieve().toBodilessEntity();
        }
        String token = servicios.emitir("identidad", List.of("exportacion"));
        byte[] zip = http().post().uri("/internal/exportacion").header("X-Token-Servicio", token).contentType(MediaType.APPLICATION_JSON).body(java.util.Map.of("negocioId", 5))
                .retrieve().body(byte[].class);
        java.util.Map<String, String> archivos = new java.util.TreeMap<>();
        try (var z = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            java.util.zip.ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                archivos.put(e.getName(), new String(z.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        assertThat(archivos.keySet()).containsExactly("equipo.csv", "equipo_locales.csv", "roles.csv", "roles_permisos.csv");
        assertThat(archivos.get("equipo.csv")).contains("ana@tienda.ec").doesNotContain("otro@negocio.ec").doesNotContain("hash").doesNotContain("$argon").doesNotContain("$2");
        assertThat(String.join("", archivos.values())).doesNotContain("otro@negocio.ec");

        assertThat(estado("POST", "/internal/exportacion", null, null, java.util.Map.of("negocioId", 5))).as("sin token de servicio").isEqualTo(401);
        assertThat(estado("POST", "/internal/exportacion", "X-Token-Servicio", servicios.emitir("identidad", List.of("alta")), java.util.Map.of("negocioId", 5)))
                .as("operación no permitida").isEqualTo(403);
        assertThat(estado("POST", "/internal/exportacion", "X-Token-Servicio", token, java.util.Map.of("negocioId", 0))).as("negocio inválido").isEqualTo(400);
    }

    @Test
    void elAltaPorHttpDevuelveLaClaveTemporalSoloLaPrimeraVez() {
        String token = servicios.emitir("identidad", List.of("alta"));
        var cuerpo = java.util.Map.of("negocioId", 5, "estado", "ACTIVO", "correo", "ana@tienda.ec", "nombre", "Ana");
        var primera = http().post().uri("/internal/altas").header("X-Token-Servicio", token).contentType(MediaType.APPLICATION_JSON)
                .body(cuerpo).retrieve().body(java.util.Map.class);
        var segunda = http().post().uri("/internal/altas").header("X-Token-Servicio", token).contentType(MediaType.APPLICATION_JSON)
                .body(cuerpo).retrieve().body(java.util.Map.class);
        assertThat(primera.get("yaExistia")).isEqualTo(false);
        assertThat((String) primera.get("claveTemporal")).hasSize(12);
        assertThat(segunda.get("yaExistia")).isEqualTo(true);
        assertThat(segunda.get("claveTemporal")).isNull();
    }

    @Test
    void laValidacionDevuelveProblemJsonConCodigo() {
        String token = servicios.emitir("identidad", List.of("login"));
        String cuerpo = http().post().uri("/internal/auth/login").header("X-Token-Servicio", token)
                .contentType(MediaType.APPLICATION_JSON).body(java.util.Map.of("correo", "", "clave", "", "tipo", "NEGOCIO"))
                .exchange((req, res) -> res.getStatusCode().value() + " " + res.getHeaders().getContentType() + " "
                        + new String(res.getBody().readAllBytes()));
        assertThat(cuerpo).startsWith("400 application/problem+json").contains("\"code\":\"VALIDACION\"");
    }

    // ---------- Superficie del administrador ----------

    private String tokenAdmin(Long reautenticadaHasta) {
        return usuarios.emitir(new ContextoUsuario(1, TipoCuenta.ADMINISTRADOR, null, null, false, null, Set.of(), Set.of(), 1L, reautenticadaHasta));
    }

    @Test
    void lasRutasDelAdministradorSonSoloDeAdministradores() {
        assertThat(estado("GET", "/admin/api/v1/administradores", null, null, null)).isEqualTo(401);
        assertThat(estado("GET", "/admin/api/v1/administradores", "X-Token-Interno", tokenUsuario(Set.of("ADMINISTRAR_EQUIPO"), EstadoNegocio.ACTIVO), null))
                .as("un dueño no entra a la superficie del administrador").isEqualTo(403);
        assertThat(estado("GET", "/admin/api/v1/administradores", "X-Token-Interno", tokenAdmin(null), null)).isEqualTo(200);
    }

    @Test
    void restablecerExigeReautenticacionVigente() {
        long ahora = java.time.Instant.now().getEpochSecond();
        assertThat(estado("POST", "/admin/api/v1/administradores/99/restablecer", "X-Token-Interno", tokenAdmin(null), null)).isEqualTo(401);
        assertThat(estado("POST", "/admin/api/v1/administradores/99/restablecer", "X-Token-Interno", tokenAdmin(ahora - 10), null))
                .as("reautenticación vencida").isEqualTo(401);
        // vigente: llega a la lógica (el administrador 99 no existe)
        assertThat(estado("POST", "/admin/api/v1/administradores/99/restablecer", "X-Token-Interno", tokenAdmin(ahora + 120), null)).isEqualTo(404);
    }
}
