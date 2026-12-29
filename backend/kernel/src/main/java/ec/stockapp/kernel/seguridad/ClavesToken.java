package ec.stockapp.kernel.seguridad;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Claves ECDSA P-256 del token interno: el gateway firma con la privada y los servicios verifican con la pública. */
public final class ClavesToken {

    private ClavesToken() {
    }

    public static KeyPair generarPar() {
        try {
            KeyPairGenerator generador = KeyPairGenerator.getInstance("EC");
            generador.initialize(new ECGenParameterSpec("secp256r1"));
            return generador.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo generar el par de claves", e);
        }
    }

    public static String privadaAPem(ECPrivateKey clave) {
        return aPem("PRIVATE KEY", clave.getEncoded());
    }

    public static String publicaAPem(ECPublicKey clave) {
        return aPem("PUBLIC KEY", clave.getEncoded());
    }

    public static ECPrivateKey leerPrivada(String pem) {
        try {
            return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(contenido(pem)));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Clave privada inválida", e);
        }
    }

    public static ECPublicKey leerPublica(String pem) {
        try {
            return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(contenido(pem)));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Clave pública inválida", e);
        }
    }

    private static String aPem(String tipo, byte[] bytes) {
        String cuerpo = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(bytes);
        return "-----BEGIN " + tipo + "-----\n" + cuerpo + "\n-----END " + tipo + "-----\n";
    }

    private static byte[] contenido(String pem) {
        String limpio = pem.replaceAll("-----(BEGIN|END) [A-Z ]+-----", "").replaceAll("\\s", "");
        return Base64.getDecoder().decode(limpio);
    }
}
