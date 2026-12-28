package edu.netwatch.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "test-secret-that-is-at-least-32-bytes-long";

    private SecurityProperties properties(String secret, Duration expiresIn) {
        SecurityProperties properties = new SecurityProperties();
        SecurityProperties.Jwt jwt = new SecurityProperties.Jwt();
        jwt.setSecret(secret);
        jwt.setExpiresIn(expiresIn);
        properties.setJwt(jwt);
        properties.setUsers(List.of());
        return properties;
    }

    @Test
    void issuedTokenVerifiesWithSameSecretAndCarriesSubjectRoleAndExpiry() {
        JwtService issuer = new JwtService(properties(SECRET, Duration.ofHours(1)));
        JwtService.IssuedToken issued = issuer.issue("operator", "OPERATOR");

        assertNotNull(issued.token());
        assertEquals(3600L, issued.expiresInSeconds());

        Optional<JwtService.VerifiedToken> verified = issuer.verify(issued.token());
        assertTrue(verified.isPresent());
        assertEquals("operator", verified.get().subject());
        assertEquals("OPERATOR", verified.get().role());
        assertTrue(verified.get().expiresAt().isAfter(java.time.Instant.now()));
    }

    @Test
    void tokenIssuedByOneInstanceVerifiesOnAnotherWithSameSecret() {
        JwtService nodeA = new JwtService(properties(SECRET, Duration.ofMinutes(30)));
        JwtService nodeB = new JwtService(properties(SECRET, Duration.ofHours(2)));

        String token = nodeA.issue("admin", "ADMIN").token();
        Optional<JwtService.VerifiedToken> verified = nodeB.verify(token);
        assertTrue(verified.isPresent());
        assertEquals("admin", verified.get().subject());
        assertEquals("ADMIN", verified.get().role());
    }

    @Test
    void tamperedPayloadIsRejected() {
        JwtService service = new JwtService(properties(SECRET, Duration.ofHours(1)));
        String token = service.issue("operator", "OPERATOR").token();
        int payloadStart = token.indexOf('.') + 1;
        int payloadEnd = token.indexOf('.', payloadStart);
        StringBuilder tampered = new StringBuilder(token);
        char original = tampered.charAt(payloadStart);
        tampered.setCharAt(payloadStart, original == 'e' ? 'f' : 'e');

        assertTrue(service.verify(tampered.toString()).isEmpty());
    }

    @Test
    void wrongSignatureIsRejected() {
        JwtService service = new JwtService(properties(SECRET, Duration.ofHours(1)));
        String token = service.issue("operator", "OPERATOR").token();
        String tampered = token.substring(0, token.lastIndexOf('.') + 1) + "AAAA";

        assertTrue(service.verify(tampered).isEmpty());
    }

    @Test
    void tokenSignedWithDifferentSecretIsRejected() {
        JwtService issuer = new JwtService(properties(SECRET, Duration.ofHours(1)));
        JwtService verifier = new JwtService(
                properties("another-secret-that-is-also-32-bytes-long", Duration.ofHours(1))
        );

        assertTrue(verifier.verify(issuer.issue("operator", "OPERATOR").token()).isEmpty());
    }

    @Test
    void missingOrGarbageTokenIsRejected() {
        JwtService service = new JwtService(properties(SECRET, Duration.ofHours(1)));
        assertTrue(service.verify(null).isEmpty());
        assertTrue(service.verify("").isEmpty());
        assertTrue(service.verify("not-a-jwt").isEmpty());
    }

    @Test
    void expiredTokenIsRejected() throws InterruptedException {
        JwtService service = new JwtService(properties(SECRET, Duration.ofSeconds(1)));
        String token = service.issue("operator", "OPERATOR").token();
        assertTrue(service.verify(token).isPresent());

        Thread.sleep(1150L);

        assertFalse(service.verify(token).isPresent());
    }

    @Test
    void shortSecretAndInvalidExpiryAreRejectedAtStartup() {
        assertThrows(IllegalStateException.class,
                () -> new JwtService(properties("too-short", Duration.ofHours(1))));
        assertThrows(IllegalStateException.class,
                () -> new JwtService(properties(SECRET, Duration.ZERO)));
        assertThrows(IllegalStateException.class,
                () -> new JwtService(properties(SECRET, null)));
    }
}

