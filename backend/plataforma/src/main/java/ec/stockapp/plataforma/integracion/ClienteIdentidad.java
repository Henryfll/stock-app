package ec.stockapp.plataforma.integracion;

import ec.stockapp.contratos.eventos.SobreEvento;

/** Lo que plataforma le pide a {@code identidad-acceso} (REST interno con token de servicio). */
public interface ClienteIdentidad {

    /** {@code claveTemporal} solo viene en la llamada que creó la cuenta; si el alta ya existía, es nula. */
    record Dueno(boolean yaExistia, Long cuentaId, String claveTemporal) {
    }

    /** Paso 2 del alta. Idempotente por negocio. Lanza CORREO_YA_EXISTE si el correo ya tiene cuenta. */
    Dueno altaDeNegocio(long negocioId, String estado, String correo, String nombre, String telefono);

    /**
     * Entrega el cambio de estado del negocio para que sus sesiones se rechacen desde ese instante (sección 3.6).
     * Es la misma lógica idempotente por versión que luego usará el consumidor de eventos.
     */
    void confirmarEstado(SobreEvento evento);

    record DuenoActual(long membresiaId, long cuentaId, String nombre, String correo, String telefono, boolean activa) {
    }

    record DuenoReemplazado(long membresiaId, long cuentaId, String claveTemporal, int diasDeVigencia) {
    }

    /** Los dueños del negocio, para que soporte elija a cuál reemplazar. */
    java.util.List<DuenoActual> duenos(long negocioId);

    /** RF-57: cambia nombre, correo y contraseña temporal del dueño y le cierra las sesiones. Lanza CORREO_YA_EXISTE o NO_ENCONTRADO. */
    DuenoReemplazado reemplazarDueno(long adminCuentaId, long negocioId, long membresiaId, String nombre, String correo, String telefono);

    record MiembroActual(long membresiaId, long cuentaId, String nombre, String correo, String rol, boolean esDueno, boolean activa) {
    }

    record AccesoRecuperado(long membresiaId, long cuentaId, String claveTemporal, int diasDeVigencia, boolean correoCambiado) {
    }

    java.util.List<MiembroActual> miembros(long negocioId);

    /** RF-47/60: contraseña temporal (y correo nuevo si se indica) para un miembro del negocio; cierra sus sesiones. */
    AccesoRecuperado recuperarAcceso(long adminCuentaId, long negocioId, long membresiaId, String correoNuevo);
}
