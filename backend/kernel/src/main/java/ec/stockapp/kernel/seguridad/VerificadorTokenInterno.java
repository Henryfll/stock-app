package ec.stockapp.kernel.seguridad;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import ec.stockapp.kernel.errores.CodigoError;
import ec.stockapp.kernel.errores.ErrorNegocio;
import java.security.interfaces.ECPublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Lo usan los servicios: comprueba la firma, el emisor y la vigencia del token interno y reconstruye el contexto.
 * Cualquier fallo es {@code NO_AUTENTICADO}; nunca se confía en un encabezado sin firma.
 */
public final class VerificadorTokenInterno {

    private static final Duration TOLERANCIA = Duration.ofSeconds(5);

    private final ECPublicKey clavePublica;
    private final Clock reloj;
    private final String emisorEsperado;

    public VerificadorTokenInterno(ECPublicKey clavePublica, Clock reloj, String emisorEsperado) {
        this.clavePublica = clavePublica;
        this.reloj = reloj;
        this.emisorEsperado = emisorEsperado;
    }

    public ContextoUsuario verificar(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new ECDSAVerifier(clavePublica))) {
                throw sinAutenticar();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (!emisorEsperado.equals(claims.getIssuer()) || claims.getExpirationTime() == null) {
                throw sinAutenticar();
            }
            if (reloj.instant().isAfter(claims.getExpirationTime().toInstant().plus(TOLERANCIA))) {
                throw sinAutenticar();
            }
            return aContexto(claims);
        } catch (ParseException | com.nimbusds.jose.JOSEException | RuntimeException e) {
            if (e instanceof ErrorNegocio error) {
                throw error;
            }
            throw sinAutenticar();
        }
    }

    private static ContextoUsuario aContexto(JWTClaimsSet claims) throws ParseException {
        String estado = claims.getStringClaim(EmisorTokenInterno.CLAIM_ESTADO);
        Boolean dueno = claims.getBooleanClaim(EmisorTokenInterno.CLAIM_DUENO);
        return new ContextoUsuario(
                Long.parseLong(claims.getSubject()),
                TipoCuenta.valueOf(claims.getStringClaim(EmisorTokenInterno.CLAIM_TIPO)),
                claims.getLongClaim(EmisorTokenInterno.CLAIM_NEGOCIO),
                claims.getLongClaim(EmisorTokenInterno.CLAIM_MEMBRESIA),
                Boolean.TRUE.equals(dueno),
                estado == null ? null : EstadoNegocio.valueOf(estado),
                Set.copyOf(claims.getStringListClaim(EmisorTokenInterno.CLAIM_PERMISOS)),
                numeros(claims.getClaim(EmisorTokenInterno.CLAIM_LOCALES)),
                claims.getLongClaim(EmisorTokenInterno.CLAIM_SESION),
                claims.getLongClaim(EmisorTokenInterno.CLAIM_REAUTENTICADA));
    }

    private static Set<Long> numeros(Object valor) {
        if (valor instanceof Collection<?> coleccion) {
            return coleccion.stream().map(n -> ((Number) n).longValue()).collect(Collectors.toUnmodifiableSet());
        }
        return Set.of();
    }

    private static ErrorNegocio sinAutenticar() {
        return new ErrorNegocio(CodigoError.NO_AUTENTICADO);
    }
}
