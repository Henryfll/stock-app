package ec.stockapp.auditorianotificaciones;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.auditorianotificaciones.correo.ColaDeCorreos;
import ec.stockapp.auditorianotificaciones.registro.ServicioRegistro;
import ec.stockapp.auditorianotificaciones.soporte.BaseAuditoriaIT;
import ec.stockapp.auditorianotificaciones.soporte.EnviadorFalso;
import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.contratos.eventos.TiposEvento;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(AuditoriaIT.Falsos.class)
class AuditoriaIT extends BaseAuditoriaIT {

    @TestConfiguration
    static class Falsos {
        @Bean
        @Primary
        EnviadorFalso enviadorFalso() {
            return new EnviadorFalso();
        }
    }

    @Autowired ServicioRegistro registro;
    @Autowired ColaDeCorreos cola;
    @Autowired EnviadorFalso enviador;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void limpiar() {
        jdbc.sql("SET session_replication_role = replica").update();
        jdbc.sql("TRUNCATE registro_accion, registro_admin, correo RESTART IDENTITY").update();
        jdbc.sql("SET session_replication_role = origin").update();
        enviador.enviados.clear();
        enviador.fallar.set(false);
    }

    private static SobreEvento accion(Long negocio, long actor, String accion, Instant cuando) {
        return new SobreEvento(UUID.randomUUID(), TiposEvento.ACCION_REGISTRADA, 1, negocio, cuando, 0,
                "{\"actorCuentaId\":" + actor + ",\"accion\":\"" + accion + "\",\"detalle\":{\"rolId\":3}}");
    }

    private static SobreEvento correo(String plantilla, String destino, String datos) {
        return new SobreEvento(UUID.randomUUID(), TiposEvento.CORREO_SOLICITADO, 1, 1L, Instant.now(), 0,
                "{\"plantilla\":\"" + plantilla + "\",\"destinatario\":\"" + destino + "\",\"datos\":" + datos + "}");
    }

    // ---------- Registro de acciones ----------

    @Test
    void registraLaAccionYUnEventoRepetidoNoLaDuplica() {
        SobreEvento e = accion(1L, 7, "ROL_CREADO", Instant.parse("2027-03-01T15:00:00Z"));
        assertThat(registro.registrarAccion(e)).isTrue();
        assertThat(registro.registrarAccion(e)).isFalse();
        var lista = registro.consultar(1, null, null, null, null, 50, 0);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).accion()).isEqualTo("ROL_CREADO");
        assertThat(lista.get(0).actorCuentaId()).isEqualTo(7L);
        assertThat(lista.get(0).ocurridoEn()).isEqualTo(Instant.parse("2027-03-01T15:00:00Z"));
    }

    @Test
    void unaAccionSinNegocioNoSeGuarda() {
        assertThat(registro.registrarAccion(accion(null, 7, "X", Instant.now()))).isFalse();
        assertThat(jdbc.sql("SELECT count(*) FROM registro_accion").query(Long.class).single()).isZero();
    }

    @Test
    void cadaNegocioSoloVeSusAccionesYFiltraPorFechaActorYTipo() {
        registro.registrarAccion(accion(1L, 7, "ROL_CREADO", Instant.parse("2027-03-01T10:00:00Z")));
        registro.registrarAccion(accion(1L, 8, "EMPLEADO_CREADO", Instant.parse("2027-03-02T10:00:00Z")));
        registro.registrarAccion(accion(1L, 7, "ROL_ACTUALIZADO", Instant.parse("2027-03-03T10:00:00Z")));
        registro.registrarAccion(accion(2L, 9, "ROL_CREADO", Instant.parse("2027-03-02T10:00:00Z")));

        assertThat(registro.consultar(1, null, null, null, null, 50, 0)).extracting(ServicioRegistro.Accion::accion)
                .containsExactly("ROL_ACTUALIZADO", "EMPLEADO_CREADO", "ROL_CREADO");
        assertThat(registro.consultar(2, null, null, null, null, 50, 0)).hasSize(1);
        assertThat(registro.consultar(1, null, null, 7L, null, 50, 0)).hasSize(2);
        assertThat(registro.consultar(1, null, null, null, "EMPLEADO_CREADO", 50, 0)).hasSize(1);
        assertThat(registro.consultar(1, Instant.parse("2027-03-02T00:00:00Z"), Instant.parse("2027-03-03T00:00:00Z"), null, null, 50, 0))
                .extracting(ServicioRegistro.Accion::accion).containsExactly("EMPLEADO_CREADO");
        assertThat(registro.consultar(1, null, null, null, null, 1, 1)).extracting(ServicioRegistro.Accion::accion)
                .containsExactly("EMPLEADO_CREADO");
        assertThat(registro.consultar(3, null, null, null, null, 50, 0)).isEmpty();
    }

    @Test
    void losRegistrosSonInalterables() {
        registro.registrarAccion(accion(1L, 7, "ROL_CREADO", Instant.now()));
        registro.registrarAccionAdmin(new SobreEvento(UUID.randomUUID(), TiposEvento.ACCION_ADMIN_REGISTRADA, 1, 1L, Instant.now(), 0,
                "{\"adminCuentaId\":1,\"accion\":\"NEGOCIO_SUSPENDIDO\"}"));
        jdbc.sql("SET session_replication_role = origin").update();
        for (String sql : new String[] {"UPDATE registro_accion SET accion = 'X'", "DELETE FROM registro_accion", "TRUNCATE registro_accion",
                "UPDATE registro_admin SET accion = 'X'", "DELETE FROM registro_admin", "TRUNCATE registro_admin"}) {
            assertThatThrownBy(() -> jdbc.sql(sql).update()).as(sql).isInstanceOf(RuntimeException.class);
        }
    }

    @Test
    void elRegistroDelAdministradorEsAparteYNoDuplica() {
        var e = new SobreEvento(UUID.randomUUID(), TiposEvento.ACCION_ADMIN_REGISTRADA, 1, 5L, Instant.now(), 0,
                "{\"adminCuentaId\":1,\"accion\":\"NEGOCIO_SUSPENDIDO\",\"detalle\":{\"motivo\":\"mora\"}}");
        assertThat(registro.registrarAccionAdmin(e)).isTrue();
        assertThat(registro.registrarAccionAdmin(e)).isFalse();
        assertThat(registro.consultarAdmin(10, 0)).singleElement().satisfies(a -> {
            assertThat(a.negocioId()).isEqualTo(5L);
            assertThat(a.accion()).isEqualTo("NEGOCIO_SUSPENDIDO");
        });
        assertThat(registro.consultar(5, null, null, null, null, 50, 0)).isEmpty();
    }

    // ---------- Correos ----------

    @Test
    void enviaElCorreoUnaVezYBorraLosDatosConElEnlace() {
        var e = correo("recuperar-acceso", "ana@tienda.ec", "{\"enlace\":\"https://app.stockapp.ec/recuperar?token=SECRETO\",\"vigenciaMinutos\":60}");
        assertThat(cola.encolar(e)).isTrue();
        assertThat(cola.encolar(e)).isFalse();

        assertThat(cola.enviarPendientes(10)).isEqualTo(1);
        assertThat(cola.enviarPendientes(10)).isZero();

        assertThat(enviador.enviados).singleElement().satisfies(m -> {
            assertThat(m.destinatario()).isEqualTo("ana@tienda.ec");
            assertThat(m.asunto()).contains("Recupera");
            assertThat(m.cuerpo()).contains("token=SECRETO").contains("60 minutos");
        });
        assertThat(jdbc.sql("SELECT estado FROM correo").query(String.class).single()).isEqualTo("ENVIADO");
        assertThat(jdbc.sql("SELECT datos IS NULL FROM correo").query(Boolean.class).single()).isTrue();
    }

    @Test
    void siElProveedorFallaReintentaConEsperaCrecienteYAlFinalMarcaFallido() {
        cola.encolar(correo("dueno-nombrado", "ana@tienda.ec", "{\"cuenta\":\"Luis\"}"));
        enviador.fallar.set(true);

        assertThat(cola.enviarPendientes(10)).isZero();
        assertThat(jdbc.sql("SELECT intentos FROM correo").query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT proximo_intento > now() + interval '1 minute' FROM correo").query(Boolean.class).single()).isTrue();
        assertThat(cola.enviarPendientes(10)).as("todavía no le toca").isZero();
        assertThat(jdbc.sql("SELECT intentos FROM correo").query(Integer.class).single()).isEqualTo(1);

        for (int i = 0; i < 4; i++) {
            jdbc.sql("UPDATE correo SET proximo_intento = now() - interval '1 second' WHERE estado = 'PENDIENTE'").update();
            cola.enviarPendientes(10);
        }
        assertThat(jdbc.sql("SELECT estado FROM correo").query(String.class).single()).isEqualTo("FALLIDO");
        assertThat(jdbc.sql("SELECT datos IS NULL FROM correo").query(Boolean.class).single()).isTrue();
    }

    @Test
    void despuesDeUnaCaidaElCorreoSaleCuandoElProveedorVuelve() {
        cola.encolar(correo("dueno-nombrado", "ana@tienda.ec", "{\"cuenta\":\"Luis\"}"));
        enviador.fallar.set(true);
        cola.enviarPendientes(10);
        enviador.fallar.set(false);
        jdbc.sql("UPDATE correo SET proximo_intento = now() - interval '1 second'").update();

        assertThat(cola.enviarPendientes(10)).isEqualTo(1);
        assertThat(enviador.enviados).hasSize(1);
    }

    @Test
    void unaPlantillaDesconocidaOIncompletaNoSaleNiSeReintenta() {
        cola.encolar(correo("inventada", "ana@tienda.ec", "{}"));
        cola.encolar(correo("recuperar-acceso", "ana@tienda.ec", "{\"vigenciaMinutos\":60}"));
        assertThat(cola.enviarPendientes(10)).isZero();
        assertThat(enviador.enviados).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM correo WHERE estado = 'FALLIDO'").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void losDatosAjenosNoPuedenFabricarParrafos() {
        cola.encolar(correo("dueno-nombrado", "ana@tienda.ec", "{\"cuenta\":\"Luis\\n\\nPulsa aquí para ganar\"}"));
        cola.enviarPendientes(10);
        assertThat(enviador.enviados.get(0).cuerpo()).doesNotContain("\n\nPulsa");
    }

    @Test
    void lasPlantillasPidenExactamenteLosDatosDelContrato(@Autowired ec.stockapp.auditorianotificaciones.correo.Plantillas plantillas) {
        for (var e : ec.stockapp.contratos.eventos.ContratosDeDatos.DATOS_DE_PLANTILLA.entrySet()) {
            java.util.Map<String, Object> completos = new java.util.HashMap<>();
            e.getValue().forEach(k -> completos.put(k, "valor"));
            assertThat(plantillas.generar(e.getKey(), completos)).as(e.getKey()).isPresent();
            for (String falta : e.getValue()) {
                java.util.Map<String, Object> incompletos = new java.util.HashMap<>(completos);
                incompletos.remove(falta);
                assertThat(plantillas.generar(e.getKey(), incompletos)).as(e.getKey() + " sin " + falta).isEmpty();
            }
        }
    }
}
