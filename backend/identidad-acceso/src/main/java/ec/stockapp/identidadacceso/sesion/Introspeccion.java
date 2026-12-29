package ec.stockapp.identidadacceso.sesion;

import java.util.Set;

/** Contexto vigente de una sesión: lo que el gateway convierte en token interno y en reglas de acceso. */
public record Introspeccion(
        long sesionId,
        long cuentaId,
        String tipo,
        String nombre,
        Long negocioId,
        Long membresiaId,
        boolean esDueno,
        String estadoNegocio,
        Set<String> permisos,
        Set<Long> locales,
        boolean claveTemporal,
        boolean terminosPendientes,
        Long reautenticadaHasta) {
}
