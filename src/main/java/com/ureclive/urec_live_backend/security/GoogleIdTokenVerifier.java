package com.ureclive.urec_live_backend.security;

import java.util.Arrays;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

@Component
public class GoogleIdTokenVerifier {
    private static final Logger logger = LoggerFactory.getLogger(GoogleIdTokenVerifier.class);
    private static final String GOOGLE_CERTS_URL = "https://www.googleapis.com/oauth2/v3/certs";
    private static final List<String> VALID_ISSUERS = List.of("accounts.google.com", "https://accounts.google.com");

    private final List<String> allowedClientIds;
    private final JwtDecoder jwtDecoder;

    @Autowired
    public GoogleIdTokenVerifier(@Value("${google.client-id:},${google.additional-client-id:}") String clientId) {
        this(clientId, NimbusJwtDecoder.withJwkSetUri(GOOGLE_CERTS_URL).build());
    }

    GoogleIdTokenVerifier(String clientId, JwtDecoder jwtDecoder) {
        this.allowedClientIds = clientId == null ? List.of() : Arrays.stream(clientId.split(","))
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .toList();
        this.jwtDecoder = jwtDecoder;
    }

    public GoogleProfile verify(String idToken) {
        if (allowedClientIds.isEmpty()) {
            throw new GoogleSignInException(GoogleSignInException.Reason.NOT_CONFIGURED,
                    "Google sign-in is not configured.");
        }

        try {
            Jwt jwt = jwtDecoder.decode(idToken);
            String issuer = jwt.getIssuer() == null ? "" : jwt.getIssuer().toString();
            String subject = jwt.getSubject();
            String email = jwt.getClaimAsString("email");
            Boolean emailVerified = jwt.getClaimAsBoolean("email_verified");

            if (!VALID_ISSUERS.contains(issuer)) {
                logger.info("Google sign-in rejected: issuer mismatch");
                throw rejected();
            }
            List<String> audience = jwt.getAudience();
            if (audience == null || allowedClientIds.stream().noneMatch(audience::contains)) {
                logger.info("Google sign-in rejected: audience mismatch");
                throw rejected();
            }
            if (subject == null || subject.isBlank()
                    || email == null || email.isBlank() || email.indexOf('@') < 1
                    || !Boolean.TRUE.equals(emailVerified)) {
                logger.info("Google sign-in rejected: invalid identity claims");
                throw rejected();
            }

            logger.info("Google sign-in token verified");
            return new GoogleProfile(subject, email.trim().toLowerCase());
        } catch (JwtException | IllegalArgumentException exception) {
            logger.info("Google sign-in rejected: JWT validation failed");
            throw rejected();
        }
    }

    private GoogleSignInException rejected() {
        return new GoogleSignInException(GoogleSignInException.Reason.REJECTED,
                "Google sign-in was rejected. Please try again.");
    }

    public record GoogleProfile(String subject, String email) {}
}
