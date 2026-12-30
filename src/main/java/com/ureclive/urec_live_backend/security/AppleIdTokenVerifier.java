package com.ureclive.urec_live_backend.security;

import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

@Component
public class AppleIdTokenVerifier {
    private final String clientId;
    private final JwtDecoder decoder;

    @Autowired
    public AppleIdTokenVerifier(@Value("${APPLE_CLIENT_ID:com.tanboyy.urecliveapp}") String clientId) {
        this(clientId, NimbusJwtDecoder.withJwkSetUri("https://appleid.apple.com/auth/keys").build());
    }

    AppleIdTokenVerifier(String clientId, JwtDecoder decoder) {
        this.clientId = clientId;
        this.decoder = decoder;
    }

    public AppleProfile verify(String token, String nonce) {
        try {
            Jwt jwt = decoder.decode(token);
            if (!"https://appleid.apple.com".equals(jwt.getClaimAsString("iss"))
                    || !jwt.getAudience().contains(clientId)
                    || jwt.getSubject() == null || jwt.getSubject().isBlank()
                    || jwt.getExpiresAt() == null || !jwt.getExpiresAt().isAfter(Instant.now())
                    || jwt.getIssuedAt() == null || jwt.getIssuedAt().isAfter(Instant.now().plusSeconds(60))
                    || !nonce.equals(jwt.getClaimAsString("nonce"))) throw rejected();
            String email = jwt.getClaimAsString("email");
            boolean verified = "true".equals(String.valueOf(jwt.getClaims().get("email_verified")));
            return new AppleProfile(jwt.getSubject(), verified ? email : null);
        } catch (AppleSignInException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw rejected();
        }
    }

    private AppleSignInException rejected() {
        return new AppleSignInException(HttpStatus.UNAUTHORIZED, "Apple sign-in was rejected. Please try again.");
    }

    public record AppleProfile(String subject, String email) {}
}
