package ec.stockapp.identidadacceso.clave;

import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Reglas de contraseña (RF-49): 8 caracteres como mínimo y no estar entre las más comunes. */
@Component
public class PoliticaClaves {

    public static final int LARGO_MINIMO = 8;
    private static final String ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";

    private final Set<String> comunes = new HashSet<>();
    private final SecureRandom azar = new SecureRandom();

    public PoliticaClaves() {
        try (InputStream in = getClass().getResourceAsStream("/contrasenas-comunes.txt")) {
            if (in != null) {
                new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines()
                        .map(l -> l.trim().toLowerCase(Locale.ROOT)).filter(l -> !l.isEmpty()).forEach(comunes::add);
            }
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer la lista de contraseñas comunes", e);
        }
    }

    public void validar(String clave) {
        if (clave == null || clave.length() < LARGO_MINIMO) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "La contraseña debe tener al menos 8 caracteres.");
        }
        if (comunes.contains(clave.toLowerCase(Locale.ROOT))) {
            throw new ErrorNegocio(CodigoError.VALIDACION, "Esa contraseña es muy común. Elige otra.");
        }
    }

    /** Contraseña temporal generada en el servidor (RF-03): 12 caracteres sin símbolos ambiguos. */
    public String generarTemporal() {
        StringBuilder sb = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            sb.append(ALFABETO.charAt(azar.nextInt(ALFABETO.length())));
        }
        return sb.toString();
    }
}
