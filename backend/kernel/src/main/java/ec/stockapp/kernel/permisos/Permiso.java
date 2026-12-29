package ec.stockapp.kernel.permisos;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * Catálogo de permisos de rol de la plataforma. Solo cambia con una nueva versión de la app (RF-05).
 * Los permisos reservados pertenecen únicamente al rol Dueño y no se pueden asignar a otros roles.
 */
public enum Permiso {
    // Asignables a cualquier rol
    VER_STOCK(false, true),
    REGISTRAR_VENTAS(false, true),
    VER_TODAS_LAS_VENTAS(false, false),
    ANULAR_VENTAS(false, false),
    REGISTRAR_DEVOLUCIONES(false, false),
    REGISTRAR_ENTRADAS(false, false),
    DAR_DE_BAJA(false, false),
    TRANSFERIR(false, false),
    HACER_CONTEOS(false, true),
    APROBAR_AJUSTES_DE_CONTEO(false, false),
    GESTIONAR_PRODUCTOS(false, false),
    CAMBIAR_PRECIOS(false, false),
    ADMINISTRAR_CATEGORIAS(false, false),
    DEFINIR_STOCK_MINIMO_Y_LOTES(false, false),
    CARGA_INICIAL_EXCEL(false, false),
    VER_COSTOS_Y_UTILIDAD(false, false),
    GESTIONAR_CLIENTES(false, true),
    DESACTIVAR_CLIENTES(false, false),
    // Reservados al rol Dueño
    ADMINISTRAR_LOCALES(true, false),
    ADMINISTRAR_EQUIPO(true, false),
    ADMINISTRAR_ROLES(true, false),
    ADMINISTRAR_DUENOS(true, false),
    VER_REGISTRO_DE_ACCIONES(true, false),
    VER_REGISTRO_DE_INGRESOS(true, false),
    CONFIGURAR_NEGOCIO(true, false),
    DESCARGAR_INFORMACION(true, false),
    SOLICITAR_BAJA_DEL_NEGOCIO(true, false);

    private final boolean reservado;
    private final boolean inicialDelVendedor;

    Permiso(boolean reservado, boolean inicialDelVendedor) {
        this.reservado = reservado;
        this.inicialDelVendedor = inicialDelVendedor;
    }

    public boolean reservado() {
        return reservado;
    }

    /** Si el rol Vendedor lo trae al crearse el negocio (el dueño puede cambiarlo). */
    public boolean inicialDelVendedor() {
        return inicialDelVendedor;
    }

    public static Set<Permiso> todos() {
        return EnumSet.allOf(Permiso.class);
    }

    /** Los que se pueden marcar al crear o editar un rol que no es el de Dueño. */
    public static Set<Permiso> asignables() {
        return EnumSet.copyOf(Arrays.stream(values()).filter(p -> !p.reservado).toList());
    }

    public static Set<Permiso> inicialesDelVendedor() {
        return EnumSet.copyOf(Arrays.stream(values()).filter(p -> p.inicialDelVendedor).toList());
    }
}
