package ec.stockapp.kernel.permisos;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PermisoTest {

    @Test
    void losReservadosNoSonAsignables() {
        assertThat(Permiso.asignables()).doesNotContain(Permiso.ADMINISTRAR_EQUIPO, Permiso.SOLICITAR_BAJA_DEL_NEGOCIO,
                Permiso.DESCARGAR_INFORMACION, Permiso.VER_REGISTRO_DE_ACCIONES);
        assertThat(Permiso.todos()).hasSize(Permiso.asignables().size() + 9);
    }

    @Test
    void elVendedorTraeLosPermisosInicialesDelDocumento() {
        assertThat(Permiso.inicialesDelVendedor()).containsExactlyInAnyOrder(
                Permiso.VER_STOCK, Permiso.REGISTRAR_VENTAS, Permiso.HACER_CONTEOS, Permiso.GESTIONAR_CLIENTES);
    }

    @Test
    void ningunInicialDelVendedorEsReservado() {
        assertThat(Permiso.inicialesDelVendedor()).noneMatch(Permiso::reservado);
    }
}
