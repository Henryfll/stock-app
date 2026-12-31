package ec.stockapp.contratos.eventos;

import java.util.List;
import java.util.Map;

/**
 * Forma de los datos de cada evento, compartida por quien lo emite y quien lo consume. Las pruebas de ambos lados
 * la usan para que un cambio de un lado rompa la compilación o la prueba del otro antes de llegar a producción.
 */
public final class ContratosDeDatos {

    /** Claves obligatorias en el nivel superior de {@code datos}, por tipo de evento. */
    public static final Map<String, List<String>> CLAVES_OBLIGATORIAS = Map.of(
            TiposEvento.ACCION_REGISTRADA, List.of("actorCuentaId", "accion", "detalle"),
            TiposEvento.ACCION_ADMIN_REGISTRADA, List.of("adminCuentaId", "accion", "detalle"),
            TiposEvento.CORREO_SOLICITADO, List.of("plantilla", "destinatario", "datos"));

    /** Datos que cada plantilla de correo necesita; quien pide el correo debe enviarlos todos. */
    public static final Map<String, List<String>> DATOS_DE_PLANTILLA = Map.of(
            "recuperar-acceso", List.of("enlace", "vigenciaMinutos"),
            "cuenta-bloqueada", List.of("cuentaBloqueada", "minutos"),
            "correo-cambiado", List.of("correoNuevo"),
            "dueno-nombrado", List.of("cuenta"),
            "dueno-quitado", List.of("cuenta"),
            "dueno-reemplazado", List.of("cuenta"),
            "acceso-recuperado-soporte", List.of("cuenta"),
            "tarifa-iva-reemplazada", List.of("anterior", "nueva"),
            "datos-negocio-corregidos", List.of("ruc", "razonSocial"));

    private ContratosDeDatos() {
    }
}
