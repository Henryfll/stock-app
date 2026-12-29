package ec.stockapp.kernel.seguridad;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Cifrado AES-256-GCM para secretos guardados en la base (por ejemplo el secreto TOTP del administrador). */
public final class CifradoSecretos {

    private static final int LARGO_IV = 12;
    private static final int BITS_ETIQUETA = 128;

    private final SecretKeySpec clave;
    private final SecureRandom azar = new SecureRandom();

    /** @param claveBase64 clave de 32 bytes en Base64 (del gestor de secretos, nunca del repositorio) */
    public CifradoSecretos(String claveBase64) {
        byte[] bytes = Base64.getDecoder().decode(claveBase64);
        if (bytes.length != 32) {
            throw new IllegalArgumentException("La clave de cifrado debe tener 32 bytes");
        }
        this.clave = new SecretKeySpec(bytes, "AES");
    }

    public static String generarClave() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    /** El IV viaja delante del texto cifrado; cada cifrado usa uno nuevo. {@code contexto} se autentica pero no se guarda. */
    public String cifrar(byte[] claro, String contexto) {
        try {
            byte[] iv = new byte[LARGO_IV];
            azar.nextBytes(iv);
            Cipher cifrador = Cipher.getInstance("AES/GCM/NoPadding");
            cifrador.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, iv));
            cifrador.updateAAD(contexto.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] cifrado = cifrador.doFinal(claro);
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar", e);
        }
    }

    public byte[] descifrar(String texto, String contexto) {
        try {
            byte[] todo = Base64.getDecoder().decode(texto);
            Cipher cifrador = Cipher.getInstance("AES/GCM/NoPadding");
            cifrador.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, todo, 0, LARGO_IV));
            cifrador.updateAAD(contexto.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return cifrador.doFinal(todo, LARGO_IV, todo.length - LARGO_IV);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("No se pudo descifrar", e);
        }
    }
}
