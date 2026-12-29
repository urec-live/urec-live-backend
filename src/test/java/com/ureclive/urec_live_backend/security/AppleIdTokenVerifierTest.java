package com.ureclive.urec_live_backend.security;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;

class AppleIdTokenVerifierTest {
    private Jwt token(String issuer, String audience, String nonce, boolean expired, boolean withEmail) {
        Instant now = Instant.now();
        Map<String, Object> claims = new HashMap<>(Map.of("iss", issuer, "aud", List.of(audience), "sub", "apple-user", "nonce", nonce));
        if (withEmail) { claims.put("email", "private@privaterelay.appleid.com"); claims.put("email_verified", "true"); }
        return new Jwt("test", now.minusSeconds(30), now.plusSeconds(expired ? -1 : 300), Map.of("alg", "RS256"), claims);
    }

    @Test void acceptsVerifiedPrivateRelayEmailAndStableSubjectWithoutEmail() {
        var verifier = new AppleIdTokenVerifier("urec", raw -> token("https://appleid.apple.com", "urec", "nonce", false, raw.equals("first")));
        assertEquals("private@privaterelay.appleid.com", verifier.verify("first", "nonce").email());
        assertEquals("apple-user", verifier.verify("repeat", "nonce").subject());
        assertNull(verifier.verify("repeat", "nonce").email());
    }

    @Test void rejectsWrongIssuerAudienceNonceExpiredAndInvalidSignature() {
        for (Jwt jwt : List.of(
                token("https://other.example", "urec", "nonce", false, true),
                token("https://appleid.apple.com", "other", "nonce", false, true),
                token("https://appleid.apple.com", "urec", "other", false, true),
                token("https://appleid.apple.com", "urec", "nonce", true, true))) {
            assertThrows(AppleSignInException.class, () -> new AppleIdTokenVerifier("urec", raw -> jwt).verify("token", "nonce"));
        }
        assertThrows(AppleSignInException.class, () -> new AppleIdTokenVerifier("urec", raw -> { throw new JwtException("invalid"); }).verify("token", "nonce"));
    }

    @Test void challengesCanOnlyBeUsedOnce() {
        var challenges = new AppleSignInChallenges();
        String nonce = challenges.issue();
        challenges.consume(nonce);
        assertThrows(AppleSignInException.class, () -> challenges.consume(nonce));
        assertThrows(AppleSignInException.class, () -> challenges.consume("unknown"));
    }
}
