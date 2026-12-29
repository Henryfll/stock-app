package ec.stockapp.contratos.eventos;

import java.util.List;

/** Tipos de evento del sistema (documento del backend, sección 3.4). Cada uno tiene un contrato versionado. */
public final class TiposEvento {

    public static final String NEGOCIO_ESTADO_CAMBIADO = "NegocioEstadoCambiado";
    public static final String NEGOCIO_DADO_DE_BAJA = "NegocioDadoDeBaja";
    public static final String TARIFA_IVA_CAMBIADA = "TarifaIvaCambiada";
    public static final String TARIFA_IVA_REEMPLAZADA = "TarifaIvaReemplazada";
    public static final String FORMA_PAGO_CAMBIADA = "FormaPagoCambiada";
    public static final String TIPO_NEGOCIO_CAMBIADO = "TipoNegocioCambiado";
    public static final String LOCAL_CREADO = "LocalCreado";
    public static final String LOCAL_ACTUALIZADO = "LocalActualizado";
    public static final String LOCAL_DESACTIVADO = "LocalDesactivado";
    public static final String ACCION_REGISTRADA = "AccionRegistrada";
    public static final String ACCION_ADMIN_REGISTRADA = "AccionAdminRegistrada";
    public static final String CORREO_SOLICITADO = "CorreoSolicitado";
    // Para la fase 2 (facturación, alertas): se publican desde el MVP aunque nadie los consuma todavía
    public static final String VENTA_REGISTRADA = "VentaRegistrada";
    public static final String VENTA_ANULADA = "VentaAnulada";
    public static final String MOVIMIENTO_REGISTRADO = "MovimientoRegistrado";

    public static final List<String> TODOS = List.of(
            NEGOCIO_ESTADO_CAMBIADO, NEGOCIO_DADO_DE_BAJA, TARIFA_IVA_CAMBIADA, TARIFA_IVA_REEMPLAZADA,
            FORMA_PAGO_CAMBIADA, TIPO_NEGOCIO_CAMBIADO, LOCAL_CREADO, LOCAL_ACTUALIZADO, LOCAL_DESACTIVADO,
            ACCION_REGISTRADA, ACCION_ADMIN_REGISTRADA, CORREO_SOLICITADO,
            VENTA_REGISTRADA, VENTA_ANULADA, MOVIMIENTO_REGISTRADO);

    private TiposEvento() {
    }
}
