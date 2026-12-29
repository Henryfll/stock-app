package ec.stockapp.kernel.seguridad;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.interfaces.ECPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Token de servicio para llamadas entre servicios en {@code /internal/**} (sección 7.4): firmado por quien llama,
 * con audiencia del servicio destino, vida corta y la lista de operaciones permitidas.
 */
public final class EmisorTokenServicio {

    static final String CLAIM_OPERACIONES = "ops";

    private final String origen;
    private final ECPrivateKey clave;
    private final Clock reloj;
    private final Duration vigencia;

    public EmisorTokenServicio(String origen, ECPrivateKey clave, Clock reloj, Duration vigencia) {
        this.origen = origen;
        this.clave = clave;
        this.reloj = reloj;
        this.vigencia = vigencia;
    }

    public String emitir(String audiencia, List<String> operaciones) {
        Instant ahora = reloj.instant();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("servicio:" + origen)
                .audience(audiencia)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(ahora))
                .expirationTime(Date.from(ahora.plus(vigencia)))
                .claim(CLAIM_OPERACIONES, operaciones)
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
            jwt.sign(new ECDSASigner(clave));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("No se pudo firmar el token de servicio", e);
        }
    }
}
