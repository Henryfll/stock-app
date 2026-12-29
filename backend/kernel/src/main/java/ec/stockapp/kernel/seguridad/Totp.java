package ec.stockapp.kernel.seguridad;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Instant;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Contraseña de un solo uso basada en tiempo (RFC 6238): HMAC-SHA1, 6 dígitos, paso de 30 segundos, el formato que
 * leen las aplicaciones autenticadoras comunes. {@link #verificar} acepta el paso anterior y el siguiente por el
 * desfase de relojes y devuelve el paso aceptado, para que quien llama impida reutilizar un código.
 */
public final class Totp {

    public static final int DIGITOS = 6;
    public static final long PASO_SEGUNDOS = 30;
    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private Totp() {
    }

    public static byte[] generarSecreto() {
        byte[] secreto = new byte[20];
        new SecureRandom().nextBytes(secreto);
        return secreto;
    }

    public static long paso(Instant instante) {
        return Math.floorDiv(instante.getEpochSecond(), PASO_SEGUNDOS);
    }

    public static String codigo(byte[] secreto, long paso) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secreto, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(paso).array());
            int desplazamiento = hash[hash.length - 1] & 0x0f;
            int binario = ((hash[desplazamiento] & 0x7f) << 24) | ((hash[desplazamiento + 1] & 0xff) << 16)
                    | ((hash[desplazamiento + 2] & 0xff) << 8) | (hash[desplazamiento + 3] & 0xff);
            return String.format("%0" + DIGITOS + "d", binario % (int) Math.pow(10, DIGITOS));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Verifica un código en la ventana de ±1 paso. Devuelve el paso aceptado, o -1 si no es válido o si el paso es
     * menor o igual a {@code ultimoPasoUsado} (código ya usado).
     */
    public static long verificar(byte[] secreto, String codigo, Instant ahora, long ultimoPasoUsado) {
        if (codigo == null || !codigo.matches("\\d{" + DIGITOS + "}")) {
            return -1;
        }
        long actual = paso(ahora);
        for (long p = actual - 1; p <= actual + 1; p++) {
            if (p > ultimoPasoUsado && iguales(codigo(secreto, p), codigo)) {
                return p;
            }
        }
        return -1;
    }

    private static boolean iguales(String a, String b) {
        return java.security.MessageDigest.isEqual(a.getBytes(), b.getBytes());
    }

    public static String aBase32(byte[] datos) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0;
        int bits = 0;
        for (byte b : datos) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                sb.append(BASE32.charAt((buffer >> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) {
            sb.append(BASE32.charAt((buffer << (5 - bits)) & 31));
        }
        return sb.toString();
    }

    public static byte[] deBase32(String texto) {
        java.io.ByteArrayOutputStream salida = new java.io.ByteArrayOutputStream();
        int buffer = 0;
        int bits = 0;
        for (char c : texto.toUpperCase().replace("=", "").toCharArray()) {
            int valor = BASE32.indexOf(c);
            if (valor < 0) {
                throw new IllegalArgumentException("Base32 inválido");
            }
            buffer = (buffer << 5) | valor;
            bits += 5;
            if (bits >= 8) {
                salida.write((buffer >> (bits - 8)) & 0xff);
                bits -= 8;
            }
        }
        return salida.toByteArray();
    }

    /** Enlace que leen las aplicaciones autenticadoras (también como código QR). */
    public static String uriDeAprovisionamiento(String emisor, String cuenta, byte[] secreto) {
        String etiqueta = java.net.URLEncoder.encode(emisor + ":" + cuenta, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
        return "otpauth://totp/" + etiqueta + "?secret=" + aBase32(secreto) + "&issuer="
                + java.net.URLEncoder.encode(emisor, java.nio.charset.StandardCharsets.UTF_8) + "&digits=" + DIGITOS + "&period=" + PASO_SEGUNDOS;
    }
}
