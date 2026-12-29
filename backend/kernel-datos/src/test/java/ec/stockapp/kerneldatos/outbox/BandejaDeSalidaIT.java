package ec.stockapp.kerneldatos.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.contratos.eventos.SobreEvento;
import ec.stockapp.contratos.eventos.TiposEvento;
import ec.stockapp.kerneldatos.consumo.ConsumidorIdempotente;
import ec.stockapp.kerneldatos.soporte.AppDePrueba;
import ec.stockapp.kerneldatos.soporte.BaseDePruebas;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = AppDePrueba.class,
        properties = "spring.flyway.locations=classpath:db/kernel,classpath:db/prueba")
class BandejaDeSalidaIT extends BaseDePruebas {

    @Autowired
    BandejaDeSalida bandeja;

    @Autowired
    ConsumidorIdempotente consumidor;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PlatformTransactionManager gestor;

    @BeforeEach
    void limpiar() {
        jdbc.sql("TRUNCATE evento_salida, evento_procesado").update();
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(gestor);
    }

    private static SobreEvento evento(String tipo) {
        return SobreEvento.nuevo(tipo, 7L, Instant.parse("2027-03-01T12:00:00Z"), 3, "{\"x\":1}");
    }

    private RelevoDeBandeja relevoCon(PublicadorDeEventos publicador, int lote) {
        return new RelevoDeBandeja(jdbc, tx(), publicador, lote);
    }

    @Test
    void elEventoSoloExisteSiSeConfirmaLaTransaccion() {
        AtomicBoolean revertir = new AtomicBoolean(true);
        assertThatThrownBy(() -> tx().executeWithoutResult(estado -> {
            bandeja.registrar(evento(TiposEvento.LOCAL_CREADO));
            if (revertir.get()) {
                throw new IllegalStateException("falla de negocio");
            }
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida").query(Long.class).single()).isZero();

        tx().executeWithoutResult(estado -> bandeja.registrar(evento(TiposEvento.LOCAL_CREADO)));
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void registrarExigeUnaTransaccionEnCurso() {
        assertThatThrownBy(() -> bandeja.registrar(evento(TiposEvento.LOCAL_CREADO)))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }

    @Test
    void elRelevoPublicaLosPendientesUnaVezYConservaSusDatos() {
        SobreEvento original = evento(TiposEvento.TARIFA_IVA_CAMBIADA);
        tx().executeWithoutResult(estado -> bandeja.registrar(original));
        List<SobreEvento> recibidos = new ArrayList<>();
        RelevoDeBandeja relevo = relevoCon(recibidos::add, 10);

        assertThat(relevo.publicarPendientes()).isEqualTo(1);
        assertThat(relevo.publicarPendientes()).isZero();

        assertThat(recibidos).hasSize(1);
        SobreEvento publicado = recibidos.get(0);
        assertThat(publicado.id()).isEqualTo(original.id());
        assertThat(publicado.tipo()).isEqualTo(TiposEvento.TARIFA_IVA_CAMBIADA);
        assertThat(publicado.negocioId()).isEqualTo(7L);
        assertThat(publicado.versionObjeto()).isEqualTo(3);
        assertThat(publicado.ocurridoEn()).isEqualTo(original.ocurridoEn());
        assertThat(publicado.datos()).contains("\"x\"");
    }

    @Test
    void siElBusFallaElEventoSigueYSeReintenta() {
        tx().executeWithoutResult(estado -> bandeja.registrar(evento(TiposEvento.LOCAL_CREADO)));
        AtomicInteger llamadas = new AtomicInteger();
        RelevoDeBandeja relevo = relevoCon(e -> {
            if (llamadas.incrementAndGet() == 1) {
                throw new IllegalStateException("bus caído");
            }
        }, 10);

        assertThat(relevo.publicarPendientes()).isZero();
        assertThat(jdbc.sql("SELECT intentos FROM evento_salida").query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT ultimo_error FROM evento_salida").query(String.class).single()).contains("bus caído");

        assertThat(relevo.publicarPendientes()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM evento_salida WHERE publicado_en IS NULL").query(Long.class).single()).isZero();
    }

    @Test
    void respetaElTamanoDelLote() {
        tx().executeWithoutResult(estado -> {
            for (int i = 0; i < 5; i++) {
                bandeja.registrar(evento(TiposEvento.LOCAL_CREADO));
            }
        });
        RelevoDeBandeja relevo = relevoCon(e -> { }, 2);

        assertThat(relevo.publicarPendientes()).isEqualTo(2);
        assertThat(relevo.publicarPendientes()).isEqualTo(2);
        assertThat(relevo.publicarPendientes()).isEqualTo(1);
    }

    @Test
    void elConsumidorAplicaCadaEventoUnaSolaVezAunqueLleguePorDuplicado() {
        UUID id = UUID.randomUUID();
        AtomicInteger efectos = new AtomicInteger();

        assertThat(consumidor.procesar("auditoria", id, efectos::incrementAndGet)).isTrue();
        assertThat(consumidor.procesar("auditoria", id, efectos::incrementAndGet)).isFalse();
        // otro consumidor del mismo evento sí lo procesa
        assertThat(consumidor.procesar("plataforma", id, efectos::incrementAndGet)).isTrue();

        assertThat(efectos.get()).isEqualTo(2);
    }

    @Test
    void siElEfectoFallaElEventoNoQuedaMarcadoYSePuedeReintentar() {
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> tx().executeWithoutResult(estado ->
                consumidor.procesar("auditoria", id, () -> { throw new IllegalStateException("falla"); })))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.sql("SELECT count(*) FROM evento_procesado").query(Long.class).single()).isZero();

        AtomicInteger efectos = new AtomicInteger();
        assertThat(consumidor.procesar("auditoria", id, efectos::incrementAndGet)).isTrue();
        assertThat(efectos.get()).isEqualTo(1);
    }
}
