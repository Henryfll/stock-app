package ec.stockapp.kernel.validadores;

/** Validación de la cédula ecuatoriana: 10 dígitos, provincia válida y dígito verificador de módulo 10. */
public final class Cedula {

    private static final int[] COEFICIENTES = {2, 1, 2, 1, 2, 1, 2, 1, 2};

    private Cedula() {
    }

    public static boolean esValida(String texto) {
        if (texto == null || !texto.matches("\\d{10}")) {
            return false;
        }
        if (!provinciaValida(texto) || digito(texto, 2) > 5) {
            return false;
        }
        int suma = 0;
        for (int i = 0; i < 9; i++) {
            int producto = digito(texto, i) * COEFICIENTES[i];
            suma += producto > 9 ? producto - 9 : producto;
        }
        int verificador = (10 - suma % 10) % 10;
        return verificador == digito(texto, 9);
    }

    static boolean provinciaValida(String texto) {
        int provincia = Integer.parseInt(texto.substring(0, 2));
        return (provincia >= 1 && provincia <= 24) || provincia == 30;
    }

    static int digito(String texto, int posicion) {
        return texto.charAt(posicion) - '0';
    }
}
