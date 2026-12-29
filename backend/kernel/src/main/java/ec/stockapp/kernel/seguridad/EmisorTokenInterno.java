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
import java.util.UUID;

/**
 * Lo usa el gateway: firma el contexto resuelto de cada petición en un token de vida corta (30 a 60 segundos).
 */
public final class EmisorTokenInterno {

    static final String CLAIM_TIPO = "tipo";
    static final String CLAIM_NEGOCIO = "neg";
    static final String CLAIM_MEMBRESIA = "mem";
    static final String CLAIM_DUENO = "dueno";
    static final String CLAIM_ESTADO = "est";
    static final String CLAIM_PERMISOS = "per";
    static final String CLAIM_LOCALES = "loc";
    static final String CLAIM_SESION = "sid";
    static final String CLAIM_REAUTENTICADA = "rea";

    private final ECPrivateKey clave;
    private final Clock reloj;
    private final Duration vigencia;
    private final String emisor;

    public EmisorTokenInterno(ECPrivateKey clave, Clock reloj, Duration vigencia, String emisor) {
        this.clave = clave;
        this.reloj = reloj;
        this.vigencia = vigencia;
        this.emisor = emisor;
    }

    public String emitir(ContextoUsuario contexto) {
        Instant ahora = reloj.instant();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(emisor)
                .subject(Long.toString(contexto.cuentaId()))
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(ahora))
                .expirationTime(Date.from(ahora.plus(vigencia)))
                .claim(CLAIM_TIPO, contexto.tipo().name())
                .claim(CLAIM_DUENO, contexto.esDueno())
                .claim(CLAIM_ESTADO, contexto.estadoNegocio() == null ? null : contexto.estadoNegocio().name())
                .claim(CLAIM_PERMISOS, contexto.permisos().stream().sorted().toList())
                .claim(CLAIM_LOCALES, contexto.locales().stream().sorted().toList());
        if (contexto.negocioId() != null) {
            claims.claim(CLAIM_NEGOCIO, contexto.negocioId());
        }
        if (contexto.sesionId() != null) {
            claims.claim(CLAIM_SESION, contexto.sesionId());
        }
        if (contexto.reautenticadaHasta() != null) {
            claims.claim(CLAIM_REAUTENTICADA, contexto.reautenticadaHasta());
        }
        if (contexto.membresiaId() != null) {
            claims.claim(CLAIM_MEMBRESIA, contexto.membresiaId());
        }
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims.build());
            jwt.sign(new ECDSASigner(clave));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("No se pudo firmar el token interno", e);
        }
    }
}
