package ec.stockapp.plataforma;

import static org.assertj.core.api.Assertions.assertThat;

import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kernel.seguridad.EmisorTokenInterno;
import ec.stockapp.kernel.seguridad.EstadoNegocio;
import ec.stockapp.kernel.seguridad.TipoCuenta;
import ec.stockapp.plataforma.negocio.ServicioNegocios;
import ec.stockapp.plataforma.soporte.BasePlataformaIT;
import ec.stockapp.plataforma.soporte.ConfiguracionDePrueba;
import ec.stockapp.plataforma.soporte.IdentidadFalsa;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Lo que solo el dueño hace con la plataforma: aceptar el aviso de la factura (BE-78) y pedir la baja (BE-34). */
@Import(ConfiguracionDePrueba.class)
class DuenoIT extends BasePlataformaIT {

    @Value("${local.server.port}") int puerto;
    @Autowired JdbcClient jdbc;
    @Autowired ServicioNegocios negocios;
    @Autowired IdentidadFalsa identidad;

    final EmisorTokenInterno emisor = new EmisorTokenInterno(clavePrivada(), Clock.systemUTC(), Duration.ofSeconds(45), "gateway");
    final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE tramite_soporte, aceptacion_aviso, solicitud_baja, exportacion, alta_negocio, negocio, registro_admin_local, evento_salida RESTART IDENTITY CASCADE").update();
        jdbc.sql("SET session_replication_role = origin").update();
        for (int n = 1; n <= 2; n++) {
            jdbc.sql("""
                    INSERT INTO negocio (ruc, razon_social, nombre_comercial, tipo_contribuyente, regimen, tipo_negocio_id, estado, dueno_correo, dueno_nombre, creado_por)
                    VALUES (:ruc, 'X', 'X', 'PERSONA_NATURAL', 'GENERAL', (SELECT min(id) FROM tipo_negocio), 'ACTIVO', 'a@b.ec', 'A', 1)
                    """).param("ruc", "17100340650" + (n == 1 ? "01" : "02")).update();
        }
        identidad.reiniciar();
    }

    private String token(long cuenta, long negocio, boolean dueno) {
        return emisor.emitir(new ContextoUsuario(cuenta, TipoCuenta.NEGOCIO, negocio, 1L, dueno, EstadoNegocio.ACTIVO, Set.of(), Set.of(), 1L));
    }

    private record R(int estado, JsonNode cuerpo) {
    }

    private R llamar(HttpMethod m, String ruta, String token, Object cuerpo) {
        var p = RestClient.builder().baseUrl("http://localhost:" + puerto).build().method(m).uri(ruta).contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            p = p.header("X-Token-Interno", token);
        }
        if (cuerpo != null) {
            p = p.body(cuerpo);
        }
        return p.exchange((q, r) -> {
            byte[] b = r.getBody().readAllBytes();
            return new R(r.getStatusCode().value(), b.length == 0 ? null : json.readTree(b));
        });
    }

    @Test
    void elDuenoAceptaElAvisoUnaVezYQuedaRegistradoQuienYCuando() {
        R antes = llamar(HttpMethod.GET, "/api/v1/avisos/factura", token(10, 1, true), null);
        assertThat(antes.cuerpo().get("aceptado").asBoolean()).isFalse();
        assertThat(antes.cuerpo().get("texto").asString()).contains("no reemplaza la factura");

        R primera = llamar(HttpMethod.POST, "/api/v1/avisos/factura/aceptar", token(10, 1, true), null);
        assertThat(primera.cuerpo().get("aceptado").asBoolean()).isTrue();
        String cuando = primera.cuerpo().get("aceptadoEn").asString();
        R segunda = llamar(HttpMethod.POST, "/api/v1/avisos/factura/aceptar", token(10, 1, true), null);
        assertThat(segunda.cuerpo().get("aceptadoEn").asString()).as("la fecha original no cambia").isEqualTo(cuando);
        assertThat(jdbc.sql("SELECT count(*) FROM aceptacion_aviso").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE tipo = 'AccionRegistrada'").query(Long.class).single()).as("solo la primera vez se registra").isEqualTo(1);

        assertThat(llamar(HttpMethod.GET, "/api/v1/avisos/factura", token(11, 1, true), null).cuerpo().get("aceptado").asBoolean()).as("otro dueño del mismo negocio acepta por su cuenta").isFalse();
        assertThat(llamar(HttpMethod.GET, "/api/v1/avisos/factura", token(10, 2, true), null).cuerpo().get("aceptado").asBoolean()).as("otro negocio").isFalse();
    }

    @Test
    void soloElDuenoLoUsa() {
        assertThat(llamar(HttpMethod.POST, "/api/v1/avisos/factura/aceptar", token(20, 1, false), null).estado()).isEqualTo(403);
        assertThat(llamar(HttpMethod.POST, "/api/v1/baja/solicitud", token(20, 1, false), Map.of("motivo", "x")).estado()).isEqualTo(403);
        assertThat(llamar(HttpMethod.POST, "/api/v1/avisos/factura/aceptar", null, null).estado()).isEqualTo(401);
    }

    @Test
    void laSolicitudDeBajaEsUnaPorNegocioSeCancelaYSeAtiendeConLaBajaDelAdministrador() {
        assertThat(llamar(HttpMethod.POST, "/api/v1/baja/solicitud", token(10, 1, true), Map.of("motivo", " ")).estado()).isEqualTo(400);
        R a = llamar(HttpMethod.POST, "/api/v1/baja/solicitud", token(10, 1, true), Map.of("motivo", "Cerramos el negocio"));
        assertThat(a.estado()).isEqualTo(200);
        assertThat(a.cuerpo().get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(a.cuerpo().get("aviso").asString()).contains("descarga tus datos");
        R b = llamar(HttpMethod.POST, "/api/v1/baja/solicitud", token(11, 1, true), Map.of("motivo", "Otra vez"));
        assertThat(b.cuerpo().get("id").asLong()).as("pedirla de nuevo devuelve la misma").isEqualTo(a.cuerpo().get("id").asLong());
        assertThat(llamar(HttpMethod.GET, "/api/v1/baja/solicitud", token(10, 2, true), null).estado()).as("otro negocio no la ve").isEqualTo(404);

        assertThat(llamar(HttpMethod.DELETE, "/api/v1/baja/solicitud", token(10, 1, true), null).cuerpo().get("estado").asString()).isEqualTo("CANCELADA");
        assertThat(llamar(HttpMethod.DELETE, "/api/v1/baja/solicitud", token(10, 1, true), null).estado()).isEqualTo(404);

        llamar(HttpMethod.POST, "/api/v1/baja/solicitud", token(10, 1, true), Map.of("motivo", "Ahora sí"));
        negocios.cambiarEstado(1, 1, ServicioNegocios.Accion.DAR_DE_BAJA, "Pedido del dueño", "1710034065001");
        assertThat(jdbc.sql("SELECT estado FROM solicitud_baja WHERE estado <> 'CANCELADA'").query(String.class).single()).isEqualTo("ATENDIDA");
        assertThat(llamar(HttpMethod.POST, "/api/v1/baja/solicitud", token(10, 1, true), Map.of("motivo", "Otra")).estado()).as("ya está de baja").isEqualTo(409);
    }

    @Autowired ec.stockapp.plataforma.negocio.ServicioCorrecciones correcciones;

    private static ec.stockapp.plataforma.negocio.ServicioCorrecciones.Correccion cambio(String ruc, String razon, String tipo) {
        return new ec.stockapp.plataforma.negocio.ServicioCorrecciones.Correccion(ruc, razon, tipo, "Cédula del titular y RUC en el SRI", "El RUC se digitó mal en el alta");
    }

    @Test
    void laCorreccionAvisaPorCorreoALosDuenosActivosYSiIdentidadCaeLaCorreccionSigueVigente() {
        identidad.duenos.add(new ec.stockapp.plataforma.integracion.ClienteIdentidad.DuenoActual(7, 100, "A", "a@t.ec", null, true));
        identidad.duenos.add(new ec.stockapp.plataforma.integracion.ClienteIdentidad.DuenoActual(8, 101, "B", "b@t.ec", null, false));
        correcciones.corregir(1, 1, cambio("1790016919001", "Sociedad Nueva S.A.", null));
        var correos = jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'CorreoSolicitado'").query(String.class).list();
        assertThat(correos).hasSize(1);
        assertThat(correos.get(0)).contains("datos-negocio-corregidos").contains("a@t.ec").contains("1790016919001").doesNotContain("b@t.ec");
        identidad.caida.set(true);
        var r = correcciones.corregir(1, 1, new ec.stockapp.plataforma.negocio.ServicioCorrecciones.Correccion(null, "Otra Razón S.A.", null, "Cédula y RUC", "Error de digitación"));
        assertThat(r.razonSocial()).isEqualTo("Otra Razón S.A.");
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE tipo = 'CorreoSolicitado'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void laCorreccionDelRucValidaGuardaElValorAnteriorYQueSeVerifico() {
        var r = correcciones.corregir(1, 1, cambio("1790016919001", "Sociedad Nueva S.A.", null));
        assertThat(r.ruc()).isEqualTo("1790016919001");
        assertThat(r.razonSocial()).isEqualTo("Sociedad Nueva S.A.");
        assertThat(r.tipoContribuyente()).as("el tipo sale del RUC").isEqualTo("SOCIEDAD");
        assertThat(r.versionObjeto()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT verificado FROM tramite_soporte").query(String.class).single()).contains("Cédula");
        assertThat(jdbc.sql("SELECT resultado->'anterior'->>'ruc' FROM tramite_soporte").query(String.class).single()).isEqualTo("1710034065001");
        assertThat(jdbc.sql("SELECT anterior->>'ruc' FROM registro_admin_local WHERE accion = 'NEGOCIO_DATOS_CORREGIDOS'").query(String.class).single()).isEqualTo("1710034065001");
    }

    @Test
    void laCorreccionRechazaRucInvalidoRepetidoTipoIncoherenteOFaltaDeVerificacion() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> correcciones.corregir(1, 1, cambio("1710034066001", null, null))).hasMessageContaining("RUC");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> correcciones.corregir(1, 1, cambio("1790016919001", null, "PERSONA_NATURAL"))).hasMessageContaining("no corresponde");
        jdbc.sql("UPDATE negocio SET ruc = '1790016919001' WHERE id = 2").update();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> correcciones.corregir(1, 1, cambio("1790016919001", null, null)))
                .isInstanceOfSatisfying(ec.stockapp.kernel.errores.ErrorNegocio.class, e -> assertThat(e.codigo()).isEqualTo(ec.stockapp.kernel.errores.CodigoError.RUC_YA_EXISTE));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> correcciones.corregir(1, 1,
                new ec.stockapp.plataforma.negocio.ServicioCorrecciones.Correccion(null, "Otra razón", null, "  ", "motivo"))).hasMessageContaining("verificaste");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> correcciones.corregir(1, 1, cambio(null, null, null))).hasMessageContaining("nada que corregir");
        assertThat(jdbc.sql("SELECT count(*) FROM tramite_soporte").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT ruc FROM negocio WHERE id = 1").query(String.class).single()).isEqualTo("1710034065001");
    }

    @Autowired ec.stockapp.plataforma.negocio.ServicioReemplazoDueno reemplazo;

    private static ec.stockapp.plataforma.negocio.ServicioReemplazoDueno.Peticion pedido(long membresia, String verificado, String traspaso) {
        return new ec.stockapp.plataforma.negocio.ServicioReemplazoDueno.Peticion(membresia, "Nueva Dueña", "nueva@tienda.ec", "0999999999", verificado, traspaso, "El dueño no puede actuar");
    }

    private void unDueno() {
        identidad.duenos.add(new ec.stockapp.plataforma.integracion.ClienteIdentidad.DuenoActual(7, 100, "Dueño Viejo", "viejo@tienda.ec", null, true));
    }

    @Test
    void elReemplazoDeDuenoVerificaRegistraYEntregaLaClaveUnaVez() {
        unDueno();
        var r = reemplazo.reemplazar(1, 1, pedido(7, "Cédula, RUC y correo registrado", null));
        assertThat(r.claveTemporal()).startsWith("Temp-");
        assertThat(r.diasDeVigencia()).isEqualTo(7);
        assertThat(r.aviso()).contains("llamada");
        assertThat(identidad.reemplazos).containsExactly("7:nueva@tienda.ec");
        assertThat(jdbc.sql("SELECT verificado FROM tramite_soporte WHERE tipo = 'REEMPLAZO_DUENO'").query(String.class).single()).contains("Cédula");
        String resultado = jdbc.sql("SELECT resultado::text FROM tramite_soporte WHERE tipo = 'REEMPLAZO_DUENO'").query(String.class).single();
        assertThat(resultado).contains("viejo@tienda.ec").contains("nueva@tienda.ec").doesNotContain("Temp-");
        assertThat(jdbc.sql("SELECT count(*) FROM registro_admin_local WHERE accion = 'DUENO_REEMPLAZADO'").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT nuevo::text || coalesce(anterior::text, '') FROM registro_admin_local WHERE accion = 'DUENO_REEMPLAZADO'").query(String.class).single()).doesNotContain("Temp-");
    }

    @Test
    void enUnaSociedadExigeElDocumentoDeTraspasoYElEstadoDelNegocioImporta() {
        unDueno();
        jdbc.sql("UPDATE negocio SET tipo_contribuyente = 'SOCIEDAD' WHERE id = 1").update();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reemplazo.reemplazar(1, 1, pedido(7, "Cédula y RUC", null))).hasMessageContaining("traspaso");
        assertThat(identidad.reemplazos).isEmpty();
        reemplazo.reemplazar(1, 1, pedido(7, "Cédula y RUC", "Acta de junta del 12/03/2027"));
        assertThat(jdbc.sql("SELECT resultado->'verificacion'->>'documentoTraspaso' FROM tramite_soporte").query(String.class).single()).contains("Acta");

        jdbc.sql("UPDATE negocio SET estado = 'DADO_DE_BAJA' WHERE id = 1").update();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reemplazo.reemplazar(1, 1, pedido(7, "Cédula y RUC", "Acta"))).hasMessageContaining("activo o suspendido");
    }

    @Test
    void elReemplazoRechazaVerificacionVaciaDuenoInexistenteCorreoRepetidoOIdentidadCaida() {
        unDueno();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reemplazo.reemplazar(1, 1, pedido(7, " ", null))).hasMessageContaining("verificaste");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reemplazo.reemplazar(1, 1, pedido(99, "Cédula y RUC", null))).isInstanceOf(ec.stockapp.kernel.errores.ErrorNegocio.class);
        identidad.correosConCuenta.add("nueva@tienda.ec");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reemplazo.reemplazar(1, 1, pedido(7, "Cédula y RUC", null)))
                .isInstanceOfSatisfying(ec.stockapp.kernel.errores.ErrorNegocio.class, e -> assertThat(e.codigo()).isEqualTo(ec.stockapp.kernel.errores.CodigoError.CORREO_YA_EXISTE));
        identidad.correosConCuenta.clear();
        identidad.caida.set(true);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reemplazo.reemplazar(1, 1, pedido(7, "Cédula y RUC", null)))
                .isInstanceOfSatisfying(ec.stockapp.kernel.errores.ErrorNegocio.class, e -> assertThat(e.codigo()).isEqualTo(ec.stockapp.kernel.errores.CodigoError.SERVICIO_NO_DISPONIBLE));
        assertThat(jdbc.sql("SELECT count(*) FROM tramite_soporte").query(Long.class).single()).as("sin cambio en identidad no hay trámite").isZero();
    }

    @Test
    void elReemplazoPorHttpSoloLoHaceUnAdministradorConReautenticacion() {
        unDueno();
        var cuerpo = Map.of("membresiaId", 7, "nombre", "Nueva", "correo", "n@t.ec", "verificado", "Cédula y RUC", "motivo", "Perdió acceso");
        assertThat(llamar(HttpMethod.POST, "/admin/api/v1/negocios/1/reemplazo-dueno", token(10, 1, true), cuerpo).estado()).as("un dueño no puede").isEqualTo(403);
        String admin = emisor.emitir(new ContextoUsuario(1, TipoCuenta.ADMINISTRADOR, null, null, false, null, Set.of(), Set.of(), 1L));
        assertThat(llamar(HttpMethod.POST, "/admin/api/v1/negocios/1/reemplazo-dueno", admin, cuerpo).estado()).as("sin reautenticar").isEqualTo(401);
        String vigente = emisor.emitir(new ContextoUsuario(1, TipoCuenta.ADMINISTRADOR, null, null, false, null, Set.of(), Set.of(), 1L, java.time.Instant.now().getEpochSecond() + 120));
        assertThat(llamar(HttpMethod.GET, "/admin/api/v1/negocios/1/duenos", vigente, null).cuerpo()).hasSize(1);
        R ok = llamar(HttpMethod.POST, "/admin/api/v1/negocios/1/reemplazo-dueno", vigente, cuerpo);
        assertThat(ok.estado()).isEqualTo(200);
        assertThat(ok.cuerpo().get("claveTemporal").asString()).startsWith("Temp-");
    }

    @Autowired ec.stockapp.plataforma.soporte.ConfiguracionDePrueba.InventarioFalso inventarioFalso;
    @Autowired ec.stockapp.plataforma.catalogo.ServicioCatalogos catalogos;

    @Test
    void laVistaPreviaDeDesactivarUnaTarifaDiceCuantosProductosAfectaYNoCambiaNada() {
        long id = jdbc.sql("SELECT id FROM tarifa_iva WHERE activa ORDER BY id LIMIT 1").query(Long.class).single();
        inventarioFalso.impacto = new ec.stockapp.plataforma.integracion.ClienteInventario.ImpactoTarifa(42, 3, java.util.List.of(1L, 2L, 3L));
        var i = catalogos.impactoDeDesactivar(id);
        assertThat(i.productos()).isEqualTo(42);
        assertThat(i.negocios()).isEqualTo(3);
        assertThat(i.mensaje()).contains("42 producto(s)").contains("notificados");
        assertThat(jdbc.sql("SELECT activa FROM tarifa_iva WHERE id = :i").param("i", id).query(Boolean.class).single()).isTrue();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> catalogos.impactoDeDesactivar(9999)).isInstanceOf(ec.stockapp.kernel.errores.ErrorNegocio.class);
        inventarioFalso.falla = true;
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> catalogos.impactoDeDesactivar(id)).isInstanceOfSatisfying(ec.stockapp.kernel.errores.ErrorNegocio.class,
                e -> assertThat(e.codigo()).isEqualTo(ec.stockapp.kernel.errores.CodigoError.SERVICIO_NO_DISPONIBLE));
        inventarioFalso.falla = false;
    }

    @Test
    void alReemplazarUnaTarifaSeAvisaALosDuenosDeLosNegociosQueLaUsaban() {
        var activas = jdbc.sql("SELECT id FROM tarifa_iva WHERE activa ORDER BY id LIMIT 2").query(Long.class).list();
        inventarioFalso.impacto = new ec.stockapp.plataforma.integracion.ClienteInventario.ImpactoTarifa(5, 1, java.util.List.of(1L));
        identidad.duenos.add(new ec.stockapp.plataforma.integracion.ClienteIdentidad.DuenoActual(7, 100, "A", "a@t.ec", null, true));
        var r = catalogos.desactivarTarifa(1, activas.get(0), activas.get(1));
        assertThat(r.activa()).isFalse();
        var correos = jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'CorreoSolicitado'").query(String.class).list();
        assertThat(correos).hasSize(1);
        assertThat(correos.get(0)).contains("tarifa-iva-reemplazada").contains("a@t.ec");
        // inventario caído: la tarifa igual se reemplaza, sin avisos
        var otras = jdbc.sql("SELECT id FROM tarifa_iva WHERE activa ORDER BY id LIMIT 2").query(Long.class).list();
        inventarioFalso.falla = true;
        assertThat(catalogos.desactivarTarifa(1, otras.get(0), otras.get(1)).activa()).isFalse();
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE tipo = 'CorreoSolicitado'").query(Long.class).single()).isEqualTo(1);
        inventarioFalso.falla = false;
    }

    @Autowired ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso recuperacion;

    @Test
    void laRecuperacionDeAccesoVerificaRegistraYNoGuardaLaClave() {
        identidad.miembros.add(new ec.stockapp.plataforma.integracion.ClienteIdentidad.MiembroActual(9, 200, "Vendedora", "v@t.ec", "Vendedor", false, true));
        var p = new ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso.Peticion(9, "nuevo@t.ec", "Cédula y correo registrado", "Perdió el celular");
        assertThat(recuperacion.miembros(1)).hasSize(1);
        var r = recuperacion.recuperar(1, 1, p);
        assertThat(r.claveTemporal()).startsWith("Temp-");
        assertThat(r.correoCambiado()).isTrue();
        assertThat(identidad.recuperaciones).containsExactly("9:nuevo@t.ec");
        String guardado = jdbc.sql("SELECT verificado || resultado::text FROM tramite_soporte WHERE tipo = 'RECUPERACION_ACCESO'").query(String.class).single();
        assertThat(guardado).contains("Cédula").contains("v@t.ec").doesNotContain("Temp-");
        assertThat(jdbc.sql("SELECT count(*) FROM registro_admin_local WHERE accion = 'ACCESO_RECUPERADO'").query(Long.class).single()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> recuperacion.recuperar(1, 1, new ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso.Peticion(9, null, " ", "x"))).hasMessageContaining("verificaste");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> recuperacion.recuperar(1, 1, new ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso.Peticion(99, null, "Cédula y correo", "x"))).isInstanceOf(ec.stockapp.kernel.errores.ErrorNegocio.class);
        identidad.correosConCuenta.add("repetido@t.ec");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> recuperacion.recuperar(1, 1, new ec.stockapp.plataforma.negocio.ServicioRecuperacionAcceso.Peticion(9, "repetido@t.ec", "Cédula y correo", "x")))
                .isInstanceOfSatisfying(ec.stockapp.kernel.errores.ErrorNegocio.class, e -> assertThat(e.codigo()).isEqualTo(ec.stockapp.kernel.errores.CodigoError.CORREO_YA_EXISTE));
        jdbc.sql("UPDATE negocio SET estado = 'DADO_DE_BAJA' WHERE id = 1").update();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> recuperacion.recuperar(1, 1, p)).hasMessageContaining("activo o suspendido");
        assertThat(jdbc.sql("SELECT count(*) FROM tramite_soporte WHERE tipo = 'RECUPERACION_ACCESO'").query(Long.class).single()).isEqualTo(1);
    }
}
