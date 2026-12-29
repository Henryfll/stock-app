package ec.stockapp.plataforma;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import ec.stockapp.plataforma.catalogo.ServicioCatalogos;
import ec.stockapp.plataforma.negocio.ServicioAlta;
import ec.stockapp.plataforma.negocio.ServicioNegocios;
import ec.stockapp.plataforma.registro.RegistroAdmin;
import ec.stockapp.plataforma.soporte.BasePlataformaIT;
import ec.stockapp.plataforma.soporte.ConfiguracionDePrueba;
import ec.stockapp.plataforma.soporte.IdentidadFalsa;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(ConfiguracionDePrueba.class)
class PlataformaIT extends BasePlataformaIT {

    static final String RUC_1 = "1710034065001"; // persona natural
    static final String RUC_2 = "1790016919001"; // sociedad privada
    static final long ADMIN = 1;

    @Autowired ServicioAlta alta;
    @Autowired ServicioNegocios negocios;
    @Autowired ServicioCatalogos catalogos;
    @Autowired RegistroAdmin registro;
    @Autowired IdentidadFalsa identidad;
    @Autowired ConfiguracionDePrueba.InventarioFalso inventario;
    @Autowired JdbcClient jdbc;

    long tipoTienda;

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE alta_negocio, negocio, registro_admin_local, evento_salida RESTART IDENTITY CASCADE").update();
        jdbc.sql("SET session_replication_role = origin").update();
        identidad.reiniciar();
        inventario.disponible = false;
        inventario.falla = false;
        inventario.creados = 0;
        // los catálogos precargados vuelven a su estado inicial; lo que crearon otras pruebas se borra
        jdbc.sql("UPDATE tarifa_iva SET activa = true, reemplazada_por = NULL, version_objeto = 1 WHERE id <= 5").update();
        jdbc.sql("DELETE FROM tarifa_iva WHERE id > 5").update();
        jdbc.sql("UPDATE forma_pago SET activa = true, version_objeto = 1 WHERE id <= 3").update();
        jdbc.sql("DELETE FROM forma_pago WHERE id > 3").update();
        jdbc.sql("DELETE FROM tipo_negocio_categoria WHERE tipo_negocio_id > 7").update();
        jdbc.sql("DELETE FROM tipo_negocio WHERE id > 7").update();
        jdbc.sql("UPDATE parametro_plataforma SET valor = '', version_objeto = 1").update();
        tipoTienda = jdbc.sql("SELECT id FROM tipo_negocio WHERE nombre = 'Tienda de barrio'").query(Long.class).single();
    }

    private ServicioAlta.Peticion peticion(String ruc, String tipo, String correo) {
        return new ServicioAlta.Peticion(ruc, "Comercial Andina S.A.", "Andina", tipo, "GENERAL", tipoTienda, null, correo, "Luis Pérez", "0999999999");
    }

    private ErrorNegocio fallo(Runnable r) {
        return (ErrorNegocio) org.assertj.core.api.Assertions.catchThrowable(r::run);
    }

    // ---------- Alta (saga) ----------

    @Test
    void elAltaCompletaActivaElNegocioYEntregaLaClaveUnaSolaVez() {
        var r = alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "luis@andina.ec"));

        assertThat(r.estado()).isEqualTo("ACTIVO");
        assertThat(r.pasos()).containsEntry("identidad", "HECHO").containsEntry("activacion", "HECHO");
        assertThat(r.claveTemporal()).startsWith("Temp-");
        assertThat(identidad.estadosConfirmados).singleElement().satisfies(e -> {
            assertThat(e.negocioId()).isEqualTo(r.negocioId());
            assertThat(e.versionObjeto()).isEqualTo(2);
            assertThat(e.datos()).contains("ACTIVO");
        });
        // la clave no se guarda en ninguna tabla ni viaja en los eventos o el registro
        String todo = "" + jdbc.sql("SELECT row_to_json(n)::text FROM negocio n").query(String.class).list()
                + jdbc.sql("SELECT row_to_json(a)::text FROM alta_negocio a").query(String.class).list()
                + jdbc.sql("SELECT row_to_json(r)::text FROM registro_admin_local r").query(String.class).list()
                + jdbc.sql("SELECT datos::text FROM evento_salida").query(String.class).list();
        assertThat(todo).doesNotContain(r.claveTemporal());
        // volver a consultar el avance nunca la devuelve
        assertThat(alta.avance(r.negocioId()).claveTemporal()).isNull();
    }

    @Test
    void elAltaPublicaElEstadoYQuedaEnElRegistroDelAdministrador() {
        var r = alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "luis@andina.ec"));

        assertThat(jdbc.sql("SELECT tipo FROM evento_salida WHERE negocio_id = :n ORDER BY ocurrido_en").param("n", r.negocioId())
                .query(String.class).list()).contains("NegocioEstadoCambiado", "AccionAdminRegistrada");
        assertThat(registro.consultar(null, null, r.negocioId(), null, null, 50, 0)).extracting(RegistroAdmin.Entrada::accion)
                .containsExactlyInAnyOrder("NEGOCIO_ALTA_INICIADA", "NEGOCIO_ALTA_COMPLETADA");
    }

    @Test
    void validaElRucYQueElTipoDeContribuyenteCorresponda() {
        assertThat(fallo(() -> alta.crear(ADMIN, peticion("1710034066001", "PERSONA_NATURAL", "a@b.ec"))).codigo()).isEqualTo(CodigoError.RUC_INVALIDO);
        assertThat(fallo(() -> alta.crear(ADMIN, peticion(RUC_1, "SOCIEDAD", "a@b.ec"))).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> alta.crear(ADMIN, peticion(RUC_2, "PERSONA_NATURAL", "a@b.ec"))).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "no-es-correo"))).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(jdbc.sql("SELECT count(*) FROM negocio").query(Long.class).single()).isZero();
        assertThat(identidad.llamadasDeAlta).isZero();
    }

    @Test
    void unRucActivoNoSePuedeRepetirNiEnMayusculasDeOtroNegocio() {
        alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "luis@andina.ec"));
        assertThat(fallo(() -> alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "otro@andina.ec"))).codigo()).isEqualTo(CodigoError.RUC_YA_EXISTE);
        assertThat(identidad.correosConCuenta).containsExactly("luis@andina.ec");
    }

    @Test
    void siElCorreoSeOcupoElAltaFallaYLiberaElRuc() {
        identidad.correosConCuenta.add("luis@andina.ec");

        assertThat(fallo(() -> alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "luis@andina.ec"))).codigo()).isEqualTo(CodigoError.CORREO_YA_EXISTE);

        assertThat(jdbc.sql("SELECT estado FROM negocio").query(String.class).single()).isEqualTo("ALTA_FALLIDA");
        var nuevo = alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "otro@andina.ec"));
        assertThat(nuevo.estado()).isEqualTo("ACTIVO");
        assertThat(jdbc.sql("SELECT count(*) FROM negocio WHERE ruc = :r").param("r", RUC_1).query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void siIdentidadEstaCaidaElAltaQuedaPendienteYSeReintentaSinDuplicar() {
        identidad.caida.set(true);
        var r = alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "luis@andina.ec"));
        assertThat(r.estado()).isEqualTo("ALTA_PENDIENTE");
        assertThat(r.pasos()).containsEntry("identidad", "PENDIENTE").containsEntry("activacion", "PENDIENTE");
        assertThat(r.ultimoError()).isEqualTo("SERVICIO_NO_DISPONIBLE");
        assertThat(r.claveTemporal()).isNull();

        identidad.caida.set(false);
        var reintento = alta.reintentar(ADMIN, r.negocioId());

        assertThat(reintento.estado()).isEqualTo("ACTIVO");
        assertThat(reintento.ultimoError()).isNull();
        assertThat(reintento.claveTemporal()).as("la cuenta se creó ahora: se muestra ahora").isNotNull();
        assertThat(fallo(() -> alta.reintentar(ADMIN, r.negocioId())).codigo()).as("ya no está pendiente").isEqualTo(CodigoError.CONFLICTO);
        assertThat(identidad.negociosCreados).hasSize(1);
    }

    @Test
    void siFallaLaConfirmacionDeActivacionSoloSeRepiteEsePaso() {
        identidad.confirmacionCaida.set(true);
        var r = alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "luis@andina.ec"));

        assertThat(r.pasos()).containsEntry("identidad", "HECHO").containsEntry("activacion", "PENDIENTE");
        assertThat(r.ultimoError()).isEqualTo("SERVICIO_NO_DISPONIBLE");
        assertThat(r.claveTemporal()).as("el dueño ya existe: la clave se entrega ahora o nunca").isNotNull();
        assertThat(negocios.ficha(r.negocioId()).estado()).isEqualTo("ACTIVO");

        identidad.confirmacionCaida.set(false);
        var listo = alta.reintentar(ADMIN, r.negocioId());

        assertThat(listo.pasos()).containsEntry("activacion", "HECHO");
        assertThat(listo.ultimoError()).isNull();
        assertThat(identidad.negociosCreados).as("no se volvió a crear la cuenta").hasSize(1);
        assertThat(identidad.estadosConfirmados).hasSize(1);
        assertThat(registro.consultar(null, "NEGOCIO_ALTA_COMPLETADA", r.negocioId(), null, null, 10, 0)).as("la activación se registra una vez").hasSize(1);
    }

    @Test
    void elPasoDeInventarioSeOmiteSiNoEstaDisponibleYSeReintentaSiFalla() {
        var sin = alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "luis@andina.ec"));
        assertThat(sin.pasos()).containsEntry("inventario", "OMITIDO");

        inventario.disponible = true;
        inventario.falla = true;
        var falla = alta.crear(ADMIN, peticion(RUC_2, "SOCIEDAD", "ana@andina.ec"));
        assertThat(falla.estado()).isEqualTo("ALTA_PENDIENTE");
        assertThat(falla.pasos()).containsEntry("identidad", "HECHO").containsEntry("inventario", "PENDIENTE");

        inventario.falla = false;
        var ok = alta.reintentar(ADMIN, falla.negocioId());
        assertThat(ok.estado()).isEqualTo("ACTIVO");
        assertThat(ok.pasos()).containsEntry("inventario", "HECHO");
        assertThat(inventario.creados).isEqualTo(1);
    }

    // ---------- Ciclo de vida ----------

    private long negocioActivo() {
        return alta.crear(ADMIN, peticion(RUC_1, "PERSONA_NATURAL", "luis@andina.ec")).negocioId();
    }

    @Test
    void suspenderYReactivarCambianElEstadoLoPublicanYLoConfirmanEnIdentidad() {
        long id = negocioActivo();
        identidad.estadosConfirmados.clear();

        var suspendido = negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.SUSPENDER, "Pago pendiente", null);
        assertThat(suspendido.estado()).isEqualTo("SUSPENDIDO");
        assertThat(suspendido.motivoEstado()).isEqualTo("Pago pendiente");
        assertThat(identidad.estadosConfirmados).singleElement().satisfies(e -> {
            assertThat(e.datos()).contains("SUSPENDIDO");
            assertThat(e.versionObjeto()).isEqualTo(suspendido.versionObjeto());
        });

        var activo = negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.REACTIVAR, "Pagó", null);
        assertThat(activo.estado()).isEqualTo("ACTIVO");
        assertThat(activo.versionObjeto()).isGreaterThan(suspendido.versionObjeto());
        assertThat(registro.consultar(ADMIN, "NEGOCIO_SUSPENDIDO", id, null, null, 10, 0)).singleElement().satisfies(e -> {
            assertThat(e.motivo()).isEqualTo("Pago pendiente");
            assertThat(e.anterior().toString()).contains("ACTIVO");
            assertThat(e.nuevo().toString()).contains("SUSPENDIDO");
        });
    }

    @Test
    void laBajaExigeElMotivoYElRucEscritoYSePuedeReactivar() {
        long id = negocioActivo();
        assertThat(fallo(() -> negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.DAR_DE_BAJA, " ", RUC_1)).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.DAR_DE_BAJA, "Cierra", "1790016919001")).codigo())
                .isEqualTo(CodigoError.VALIDACION);
        assertThat(negocios.ficha(id).estado()).isEqualTo("ACTIVO");

        assertThat(negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.DAR_DE_BAJA, "Cierra", RUC_1).estado()).isEqualTo("DADO_DE_BAJA");
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE tipo = 'NegocioDadoDeBaja'").query(Long.class).single()).isEqualTo(1);
        assertThat(negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.REACTIVAR, "Se equivocaron", null).estado()).isEqualTo("ACTIVO");
    }

    @Test
    void lasTransicionesInvalidasSeRechazan() {
        long id = negocioActivo();
        assertThat(negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.REACTIVAR, "x", null).estado()).as("ya está activo: no hay nada que cambiar").isEqualTo("ACTIVO");
        assertThat(fallo(() -> negocios.cambiarEstado(ADMIN, 999, ServicioNegocios.Accion.SUSPENDER, "x", null)).codigo()).isEqualTo(CodigoError.NO_ENCONTRADO);
        jdbc.sql("UPDATE negocio SET estado = 'ALTA_PENDIENTE' WHERE id = :id").param("id", id).update();
        assertThat(fallo(() -> negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.SUSPENDER, "x", null)).codigo()).isEqualTo(CodigoError.CONFLICTO);
    }

    @Test
    void siIdentidadNoConfirmaElEstadoQuedaGuardadoYRepetirLoConfirma() {
        long id = negocioActivo();
        identidad.estadosConfirmados.clear();
        identidad.caida.set(true);

        assertThat(fallo(() -> negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.SUSPENDER, "Mora", null)).codigo())
                .isEqualTo(CodigoError.SERVICIO_NO_DISPONIBLE);
        assertThat(negocios.ficha(id).estado()).as("el cambio quedó registrado").isEqualTo("SUSPENDIDO");

        identidad.caida.set(false);
        assertThat(negocios.cambiarEstado(ADMIN, id, ServicioNegocios.Accion.SUSPENDER, "Mora", null).estado()).isEqualTo("SUSPENDIDO");
        assertThat(identidad.estadosConfirmados).singleElement().satisfies(e -> assertThat(e.datos()).contains("SUSPENDIDO"));
        assertThat(registro.consultar(null, "NEGOCIO_SUSPENDIDO", id, null, null, 10, 0)).as("repetir no duplica el registro").hasSize(1);
    }

    // ---------- Búsqueda ----------

    @Test
    void buscaSinDistinguirMayusculasNiTildesPorNombreRucDuenoYEstado() {
        long a = alta.crear(ADMIN, new ServicioAlta.Peticion(RUC_1, "Panadería Los Álamos", "Panadería Álamos", "PERSONA_NATURAL", "GENERAL",
                tipoTienda, null, "maria@alamos.ec", "María Núñez", null)).negocioId();
        alta.crear(ADMIN, new ServicioAlta.Peticion(RUC_2, "Ferretería El Tornillo", "El Tornillo", "SOCIEDAD", "GENERAL",
                tipoTienda, null, "pedro@tornillo.ec", "Pedro Gómez", null));
        negocios.cambiarEstado(ADMIN, a, ServicioNegocios.Accion.SUSPENDER, "x", null);

        assertThat(negocios.buscar("PANADERIA", null, null, 10, 0).items()).extracting(ServicioNegocios.Negocio::id).containsExactly(a);
        assertThat(negocios.buscar("alamos", null, null, 10, 0).total()).isEqualTo(1);
        assertThat(negocios.buscar("maria nunez", null, null, 10, 0).total()).isEqualTo(1);
        assertThat(negocios.buscar(RUC_2, null, null, 10, 0).items()).hasSize(1);
        assertThat(negocios.buscar("tornillo.ec", null, null, 10, 0).total()).isEqualTo(1);
        assertThat(negocios.buscar(null, "SUSPENDIDO", null, 10, 0).items()).extracting(ServicioNegocios.Negocio::id).containsExactly(a);
        assertThat(negocios.buscar(null, null, "nombre", 10, 0).items()).extracting(ServicioNegocios.Negocio::nombreComercial)
                .containsExactly("El Tornillo", "Panadería Álamos");
        assertThat(negocios.buscar(null, null, "-nombre", 1, 1).items()).hasSize(1);
        assertThat(negocios.buscar("'; DROP TABLE negocio; --", null, "-nombre; DROP", 10, 0).items()).isEmpty();
        assertThat(negocios.resumen()).containsEntry("ACTIVO", 1L).containsEntry("SUSPENDIDO", 1L).containsEntry("ALTA_FALLIDA", 0L);
    }

    // ---------- Catálogos ----------

    @Test
    void elCatalogoViajaPrecargado() {
        assertThat(catalogos.tarifas()).extracting(ServicioCatalogos.Tarifa::nombre).contains("IVA 15 %", "IVA 0 %", "Exento de IVA", "No objeto de IVA");
        assertThat(catalogos.formasDePago()).extracting(ServicioCatalogos.FormaPago::nombre).contains("Efectivo", "Transferencia", "Tarjeta");
        assertThat(catalogos.tiposDeNegocio()).anySatisfy(t -> {
            assertThat(t.nombre()).isEqualTo("Alimentos y bebidas");
            assertThat(t.controlaLotes()).isTrue();
            assertThat(t.categorias()).isNotEmpty();
        });
    }

    @Test
    void cambiarUnaTarifaSubeLaVersionLaRegistraYLaPublica() {
        var t = catalogos.crearTarifa(ADMIN, "IVA 8 %", "GRAVADA", new BigDecimal("8"), LocalDate.of(2027, 6, 1));
        assertThat(t.porcentaje()).isEqualByComparingTo("8.00");
        assertThat(t.versionObjeto()).isEqualTo(1);

        var cambiada = catalogos.actualizarTarifa(ADMIN, t.id(), null, new BigDecimal("9.5"), null);
        assertThat(cambiada.versionObjeto()).isEqualTo(2);
        assertThat(cambiada.porcentaje()).isEqualByComparingTo("9.50");

        assertThat(jdbc.sql("SELECT version_objeto FROM evento_salida WHERE tipo = 'TarifaIvaCambiada' ORDER BY version_objeto")
                .query(Long.class).list()).containsExactly(1L, 2L);
        assertThat(registro.consultar(ADMIN, "TARIFA_IVA_CAMBIADA", null, null, null, 10, 0)).singleElement().satisfies(e -> {
            assertThat(e.anterior().toString()).contains("8");
            assertThat(e.nuevo().toString()).contains("9.5");
        });
    }

    @Test
    void lasTarifasSeValidanYDesactivarExigeUnaReemplazanteActiva() {
        assertThat(fallo(() -> catalogos.crearTarifa(ADMIN, "Mala", "GRAVADA", BigDecimal.ZERO, LocalDate.now())).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> catalogos.crearTarifa(ADMIN, "Mala", "CERO", new BigDecimal("5"), LocalDate.now())).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> catalogos.crearTarifa(ADMIN, "Mala", "GRAVADA", new BigDecimal("101"), LocalDate.now())).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> catalogos.crearTarifa(ADMIN, "iva 15 %", "GRAVADA", new BigDecimal("15"), LocalDate.now())).codigo()).as("nombre repetido")
                .isEqualTo(CodigoError.CONFLICTO);

        long quince = jdbc.sql("SELECT id FROM tarifa_iva WHERE nombre = 'IVA 15 %'").query(Long.class).single();
        long cinco = jdbc.sql("SELECT id FROM tarifa_iva WHERE nombre = 'IVA 5 %'").query(Long.class).single();
        assertThat(fallo(() -> catalogos.desactivarTarifa(ADMIN, quince, null)).codigo()).isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> catalogos.desactivarTarifa(ADMIN, quince, quince)).codigo()).isEqualTo(CodigoError.VALIDACION);

        var desactivada = catalogos.desactivarTarifa(ADMIN, cinco, quince);
        assertThat(desactivada.activa()).isFalse();
        assertThat(desactivada.reemplazadaPor()).isEqualTo(quince);
        assertThat(fallo(() -> catalogos.desactivarTarifa(ADMIN, quince, cinco)).codigo()).as("la reemplazante inactiva no sirve").isEqualTo(CodigoError.VALIDACION);
        assertThat(fallo(() -> catalogos.actualizarTarifa(ADMIN, cinco, "Otro", null, null)).codigo()).as("inactiva no se edita").isEqualTo(CodigoError.CONFLICTO);
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE tipo = 'TarifaIvaReemplazada'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void lasFormasDePagoSeInactivanPeroNoSeBorranYSiempreQuedaUna() {
        var nueva = catalogos.crearFormaDePago(ADMIN, "Cheque");
        var inactiva = catalogos.actualizarFormaDePago(ADMIN, nueva.id(), null, false);
        assertThat(inactiva.activa()).isFalse();
        assertThat(inactiva.versionObjeto()).isEqualTo(2);
        assertThat(fallo(() -> catalogos.crearFormaDePago(ADMIN, "cheque")).codigo()).isEqualTo(CodigoError.CONFLICTO);
        for (var f : catalogos.formasDePago().stream().filter(ServicioCatalogos.FormaPago::activa).limit(2).toList()) {
            catalogos.actualizarFormaDePago(ADMIN, f.id(), null, false);
        }
        long ultima = catalogos.formasDePago().stream().filter(ServicioCatalogos.FormaPago::activa).findFirst().orElseThrow().id();
        assertThat(fallo(() -> catalogos.actualizarFormaDePago(ADMIN, ultima, null, false)).codigo()).isEqualTo(CodigoError.CONFLICTO);
    }

    @Test
    void losTiposDeNegocioLlevanSusCategoriasYSePublicanCompletos() {
        var t = catalogos.crearTipoDeNegocio(ADMIN, "Papelería", false, List.of("Útiles", "Útiles", " ", "Oficina"));
        assertThat(t.categorias()).containsExactly("Oficina", "Útiles");
        var cambiado = catalogos.actualizarTipoDeNegocio(ADMIN, t.id(), null, true, null, List.of("Escolar"));
        assertThat(cambiado.controlaLotes()).isTrue();
        assertThat(cambiado.categorias()).containsExactly("Escolar");
        assertThat(cambiado.versionObjeto()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT datos::text FROM evento_salida WHERE tipo = 'TipoNegocioCambiado' ORDER BY version_objeto DESC LIMIT 1")
                .query(String.class).single()).contains("Escolar");
        assertThat(fallo(() -> catalogos.crearTipoDeNegocio(ADMIN, "papelería", false, null)).codigo()).isEqualTo(CodigoError.CONFLICTO);
    }

    @Test
    void elContactoDeSoporteSoloAceptaNumeros() {
        assertThat(catalogos.actualizarContacto(ADMIN, "022345678", "+593999999999").whatsapp()).isEqualTo("+593999999999");
        assertThat(catalogos.contacto().telefono()).isEqualTo("022345678");
        assertThat(fallo(() -> catalogos.actualizarContacto(ADMIN, "llámame", null)).codigo()).isEqualTo(CodigoError.VALIDACION);
    }

    // ---------- Registro del administrador ----------

    @Test
    void elRegistroDelAdministradorEsInalterableYSeFiltra() {
        catalogos.crearFormaDePago(ADMIN, "Cheque");
        catalogos.crearFormaDePago(2, "Dinero electrónico");

        assertThat(registro.consultar(null, null, null, null, null, 50, 0)).hasSize(2);
        assertThat(registro.consultar(2L, null, null, null, null, 50, 0)).singleElement().satisfies(e -> assertThat(e.adminCuentaId()).isEqualTo(2));
        assertThat(registro.consultar(null, "FORMA_PAGO_CREADA", null, null, null, 1, 1)).hasSize(1);
        assertThat(registro.consultar(null, "NO_EXISTE", null, null, null, 50, 0)).isEmpty();

        for (String sql : new String[] {"UPDATE registro_admin_local SET accion = 'X'", "DELETE FROM registro_admin_local", "TRUNCATE registro_admin_local"}) {
            assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql).isInstanceOf(RuntimeException.class);
        }
    }

    @Test
    void sinTransaccionNoSePuedeRegistrar() {
        // el registro nunca se escribe suelto: siempre va con el cambio que describe
        assertThatThrownBy(() -> registro.registrar(ADMIN, "X", null, null, null, null)).isInstanceOf(RuntimeException.class);
    }
}
