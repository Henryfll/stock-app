package ec.stockapp.identidadacceso.clave;

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

/** Argon2id con los parámetros mínimos de OWASP (19 MiB, 2 iteraciones, 1 hilo). */
@Component
public class HashClaves {

    private final Argon2PasswordEncoder codificador = new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);
    // Se compara contra este hash cuando el correo no existe, para que el tiempo no delate qué correos están registrados.
    private final String hashFalso = codificador.encode("no-existe-esta-clave");

    public String hashear(String clave) {
        return codificador.encode(clave);
    }

    public boolean coincide(String clave, String hash) {
        return codificador.matches(clave, hash);
    }

    public void gastarTiempoComoSiVerificara(String clave) {
        codificador.matches(clave, hashFalso);
    }
}
