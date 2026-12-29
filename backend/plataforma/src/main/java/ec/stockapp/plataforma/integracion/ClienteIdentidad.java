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
}
