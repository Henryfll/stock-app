package ec.stockapp.kerneldatos.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ec.stockapp.kernel.seguridad.ContextoActual;
import ec.stockapp.kernel.seguridad.ContextoUsuario;
import ec.stockapp.kerneldatos.soporte.AppDePrueba;
import ec.stockapp.kerneldatos.soporte.BaseDePruebas;
import ec.stockapp.kerneldatos.soporte.ProductoPrueba;
import ec.stockapp.kerneldatos.soporte.RepositorioProductoPrueba;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Pruebas obligatorias entre negocios (RNF-12): un negocio jamás ve ni toca datos de otro. */
@SpringBootTest(classes = AppDePrueba.class,
        properties = "spring.flyway.locations=classpath:db/kernel,classpath:db/prueba")
class AislamientoPorNegocioIT extends BaseDePruebas {

    @Autowired
    RepositorioProductoPrueba repositorio;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void limpiar() {
        jdbc.sql("TRUNCATE producto_prueba").update();
    }

    private <T> T como(long negocioId, java.util.function.Supplier<T> accion) {
        try (var ignorado = ContextoActual.usar(ContextoUsuario.deSistema(negocioId))) {
            return accion.get();
        }
    }

    @Test
    void guardaElNegocioDelContextoSinQueLoIndiqueElCodigo() {
        ProductoPrueba guardado = como(1, () -> repositorio.saveAndFlush(new ProductoPrueba("Arroz")));
        assertThat(guardado.getNegocioId()).isEqualTo(1L);
        assertThat(jdbc.sql("SELECT negocio_id FROM producto_prueba WHERE id = :id").param("id", guardado.getId())
                .query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    void cadaNegocioSoloVeSusPropiosRegistros() {
        como(1, () -> repositorio.saveAndFlush(new ProductoPrueba("Arroz del negocio 1")));
        como(2, () -> repositorio.saveAndFlush(new ProductoPrueba("Azúcar del negocio 2")));

        List<ProductoPrueba> delUno = como(1, () -> repositorio.findAll());
        List<ProductoPrueba> delDos = como(2, () -> repositorio.findAll());

        assertThat(delUno).extracting(ProductoPrueba::getNombre).containsExactly("Arroz del negocio 1");
        assertThat(delDos).extracting(ProductoPrueba::getNombre).containsExactly("Azúcar del negocio 2");
    }

    @Test
    void noSePuedeLeerPorIdUnRegistroDeOtroNegocio() {
        Long idDelNegocioUno = como(1, () -> repositorio.saveAndFlush(new ProductoPrueba("Secreto"))).getId();

        assertThat(como(2, () -> repositorio.findById(idDelNegocioUno))).isEmpty();
        assertThat(como(1, () -> repositorio.findById(idDelNegocioUno))).isPresent();
    }

    @Test
    void noSePuedeBorrarUnRegistroDeOtroNegocio() {
        Long id = como(1, () -> repositorio.saveAndFlush(new ProductoPrueba("Protegido"))).getId();

        como(2, () -> {
            repositorio.deleteById(id);
            repositorio.flush();
            return null;
        });

        assertThat(como(1, () -> repositorio.findById(id))).isPresent();
    }

    @Test
    void sinNegocioEnElContextoNoSeVeNadaNiSePuedeEscribir() {
        como(1, () -> repositorio.saveAndFlush(new ProductoPrueba("Del negocio 1")));

        assertThat(repositorio.findAll()).isEmpty();
        assertThatThrownBy(() -> repositorio.saveAndFlush(new ProductoPrueba("Huérfano"))).isInstanceOf(RuntimeException.class);

        ContextoUsuario admin = new ContextoUsuario(1, ec.stockapp.kernel.seguridad.TipoCuenta.ADMINISTRADOR,
                null, null, false, null, java.util.Set.of(), java.util.Set.of(), null);
        try (var ignorado = ContextoActual.usar(admin)) {
            assertThat(repositorio.findAll()).isEmpty();
            assertThatThrownBy(() -> repositorio.saveAndFlush(new ProductoPrueba("Del admin"))).isInstanceOf(RuntimeException.class);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM producto_prueba").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void sinContextoElResolvedorDevuelveElNegocioInexistente() {
        assertThat(new ResolvedorDeNegocio().resolveCurrentTenantIdentifier()).isEqualTo(ResolvedorDeNegocio.SIN_NEGOCIO);
    }
}
