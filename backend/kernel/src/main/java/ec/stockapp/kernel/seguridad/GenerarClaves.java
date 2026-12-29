package ec.stockapp.kernel.seguridad;

import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;

/**
 * Genera un par de claves para desarrollo local: {@code java -cp kernel.jar ec.stockapp.kernel.seguridad.GenerarClaves}.
 * La privada va solo al gateway ({@code GATEWAY_CLAVE_PRIVADA}); la pública, a los demás servicios
 * ({@code TOKEN_INTERNO_CLAVE_PUBLICA}). En producción las claves viven en el gestor de secretos.
 */
public final class GenerarClaves {

    private GenerarClaves() {
    }

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--cifrado")) {
            System.out.println(CifradoSecretos.generarClave()); // para TOTP_CLAVE_CIFRADO
            return;
        }
        KeyPair par = ClavesToken.generarPar();
        System.out.println(ClavesToken.privadaAPem((ECPrivateKey) par.getPrivate()));
        System.out.println(ClavesToken.publicaAPem((ECPublicKey) par.getPublic()));
    }
}
