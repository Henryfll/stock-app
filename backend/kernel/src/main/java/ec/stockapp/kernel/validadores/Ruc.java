package ec.stockapp.kernel.validadores;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;

/**
 * Validación del RUC (RF-55): 13 dígitos, provincia válida, terminación 001 y dígito verificador.
 * Soporta persona natural (tercer dígito 0 a 5, como la cédula) y sociedad privada (tercer dígito 9).
 * Las entidades públicas (tercer dígito 6) no se aceptan en el MVP.
 *
 * <p>Los coeficientes deben contrastarse con la documentación oficial del SRI antes del lanzamiento.
 */
public final class Ruc {

    private static final int[] COEFICIENTES_SOCIEDAD_PRIVADA = {4, 3, 2, 7, 6, 5, 4, 3, 2};

    private Ruc() {
    }

    public enum Tipo {
        PERSONA_NATURAL,
        SOCIEDAD_PRIVADA
    }

    public static boolean esValido(String texto) {
        return tipo(texto) != null;
    }

    /** Devuelve el tipo de contribuyente que indica el RUC, o {@code null} si no es válido. */
    public static Tipo tipo(String texto) {
        if (texto == null || !texto.matches("\\d{13}") || !texto.endsWith("001")) {
            return null;
        }
        if (!Cedula.provinciaValida(texto)) {
            return null;
        }
        int tercero = Cedula.digito(texto, 2);
        if (tercero <= 5) {
            return Cedula.esValida(texto.substring(0, 10)) ? Tipo.PERSONA_NATURAL : null;
        }
        if (tercero == 9) {
            return verificadorSociedad(texto) ? Tipo.SOCIEDAD_PRIVADA : null;
        }
        return null;
    }

    public static void validar(String texto) {
        if (!esValido(texto)) {
            throw new ErrorNegocio(CodigoError.RUC_INVALIDO);
        }
    }

    private static boolean verificadorSociedad(String texto) {
        int suma = 0;
        for (int i = 0; i < 9; i++) {
            suma += Cedula.digito(texto, i) * COEFICIENTES_SOCIEDAD_PRIVADA[i];
        }
        int residuo = suma % 11;
        int verificador = residuo == 0 ? 0 : 11 - residuo;
        return verificador != 10 && verificador == Cedula.digito(texto, 9);
    }
}
