package ec.stockapp.kernel.seguridad;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;

/** Verifica el token de servicio: firma, audiencia propia, vigencia y que la operación pedida esté permitida. */
public final class VerificadorTokenServicio {

    private static final Duration TOLERANCIA = Duration.ofSeconds(5);

    /** Resultado de una verificación correcta. */
    public record Llamada(String origen, List<String> operaciones) {

        public boolean permite(String operacion) {
            return operaciones.contains(operacion) || operaciones.contains("*");
        }
    }

    private final Function<String, ECPublicKey> clavePorOrigen;
    private final Clock reloj;
    private final String audiencia;

    /** Una sola clave para cualquier origen (pruebas y el caso del gateway). */
    public VerificadorTokenServicio(ECPublicKey clavePublica, Clock reloj, String audiencia) {
        this(origen -> clavePublica, reloj, audiencia);
    }

    /** Cada servicio que llama firma con su propia clave; un origen sin clave registrada se rechaza. */
    public VerificadorTokenServicio(Function<String, ECPublicKey> clavePorOrigen, Clock reloj, String audiencia) {
        this.clavePorOrigen = clavePorOrigen;
        this.reloj = reloj;
        this.audiencia = audiencia;
    }

    public Llamada verificar(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            String emisor = claims.getIssuer();
            if (emisor == null || !emisor.startsWith("servicio:")) {
                throw rechazo();
            }
            // la clave se elige por el origen declarado y la firma debe corresponder a ella: no se confía en el origen sin firma válida
            ECPublicKey clavePublica = clavePorOrigen.apply(emisor.substring("servicio:".length()));
            if (clavePublica == null || !JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm())
                    || !jwt.verify(new ECDSAVerifier(clavePublica))) {
                throw rechazo();
            }
            if ( claims.getAudience() == null
                    || !claims.getAudience().contains(audiencia) || claims.getExpirationTime() == null
                    || reloj.instant().isAfter(claims.getExpirationTime().toInstant().plus(TOLERANCIA))) {
                throw rechazo();
            }
            return new Llamada(emisor.substring("servicio:".length()),
                    List.copyOf(claims.getStringListClaim(EmisorTokenServicio.CLAIM_OPERACIONES)));
        } catch (ErrorNegocio e) {
            throw e;
        } catch (Exception e) {
            throw rechazo();
        }
    }

    private static ErrorNegocio rechazo() {
        return new ErrorNegocio(CodigoError.NO_AUTENTICADO);
    }
}
