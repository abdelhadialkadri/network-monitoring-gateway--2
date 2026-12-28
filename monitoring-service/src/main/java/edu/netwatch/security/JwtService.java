package edu.netwatch.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Issues and verifies the HS256 operator JWTs.
 *
 * <p>Both monitoring-service instances are started with the same
 * {@code netwatch.jwt.secret}, so a token minted by node A verifies on node B.
 */
@Component
public class JwtService {

    public static final String ROLE_CLAIM = "role";
    public static final String ROLE_OPERATOR = "OPERATOR";
    public static final String ROLE_ADMIN = "ADMIN";

    public record IssuedToken(String token, long expiresInSeconds) {}

    public record VerifiedToken(String subject, String role, Instant expiresAt) {}

    private final SecretKeySpec key;
    private final Duration expiresIn;

    public JwtService(SecurityProperties properties) {
        SecurityProperties.Jwt jwt = properties.getJwt();
        String secret = jwt == null ? null : jwt.getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "netwatch.jwt.secret must be configured and at least 32 bytes long for HS256"
            );
        }
        Duration configuredExpiry = jwt.getExpiresIn();
        if (configuredExpiry == null || configuredExpiry.isZero() || configuredExpiry.isNegative()
                || configuredExpiry.toSeconds() <= 0) {
            throw new IllegalStateException("netwatch.jwt.expires-in must be a positive duration");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.expiresIn = configuredExpiry;
    }

    public IssuedToken issue(String username, String role) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("JWT subject must not be blank");
        }
        if (!ROLE_OPERATOR.equals(role) && !ROLE_ADMIN.equals(role)) {
            throw new IllegalArgumentException("Unsupported role: " + role);
        }

        Instant now = Instant.now();
        Instant expiry = now.plus(expiresIn);
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(username)
                .claim(ROLE_CLAIM, role)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiry))
                .build();
        SignedJWT signedJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        try {
            signedJwt.sign(new MACSigner(key));
        } catch (JOSEException ex) {
            throw new IllegalStateException("Unable to sign JWT", ex);
        }
        return new IssuedToken(signedJwt.serialize(), expiresIn.toSeconds());
    }

    /**
     * Verifies the signature, HS256 algorithm, expiry and role claim.
     * Returns empty for any missing, malformed, tampered or expired token.
     */
    public Optional<VerifiedToken> verify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            SignedJWT signedJwt = SignedJWT.parse(token.trim());
            if (!JWSAlgorithm.HS256.equals(signedJwt.getHeader().getAlgorithm())) {
                return Optional.empty();
            }
            if (!signedJwt.verify(new MACVerifier(key))) {
                return Optional.empty();
            }
            JWTClaimsSet claims = signedJwt.getJWTClaimsSet();
            Date expiration = claims.getExpirationTime();
            if (expiration == null || !expiration.toInstant().isAfter(Instant.now())) {
                return Optional.empty();
            }
            String subject = claims.getSubject();
            String role = claims.getStringClaim(ROLE_CLAIM);
            if (subject == null || subject.isBlank()
                    || (!ROLE_OPERATOR.equals(role) && !ROLE_ADMIN.equals(role))) {
                return Optional.empty();
            }
            return Optional.of(new VerifiedToken(subject, role, expiration.toInstant()));
        } catch (ParseException | JOSEException ex) {
            return Optional.empty();
        }
    }
}

