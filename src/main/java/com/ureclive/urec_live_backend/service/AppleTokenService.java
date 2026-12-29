package com.ureclive.urec_live_backend.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.ureclive.urec_live_backend.security.AppleSignInException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.crypto.encrypt.Encryptors;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;

@Service
public class AppleTokenService {
    private final String clientId;
    private final String teamId;
    private final String keyId;
    private final String keyPath;
    private final String encryptionPassword;
    private final String encryptionSalt;
    private final RestClient client;

    @Autowired
    public AppleTokenService(
            @Value("${APPLE_CLIENT_ID:com.tanboyy.urecliveapp}") String clientId,
            @Value("${APPLE_TEAM_ID:}") String teamId,
            @Value("${APPLE_KEY_ID:}") String keyId,
            @Value("${APPLE_PRIVATE_KEY_PATH:}") String keyPath,
            @Value("${APPLE_TOKEN_ENCRYPTION_PASSWORD:}") String encryptionPassword,
            @Value("${APPLE_TOKEN_ENCRYPTION_SALT:}") String encryptionSalt) {
        this(clientId, teamId, keyId, keyPath, encryptionPassword, encryptionSalt, appleClient());
    }

    AppleTokenService(String clientId, String teamId, String keyId, String keyPath,
                      String encryptionPassword, String encryptionSalt, RestClient client) {
        this.clientId = clientId;
        this.teamId = teamId;
        this.keyId = keyId;
        this.keyPath = keyPath;
        this.encryptionPassword = encryptionPassword;
        this.encryptionSalt = encryptionSalt;
        this.client = client;
    }

    private static RestClient appleClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(20));
        return RestClient.builder().baseUrl("https://appleid.apple.com").requestFactory(factory).build();
    }

    public void requireConfigured() {
        if (teamId.isBlank() || keyId.isBlank() || keyPath.isBlank()
                || encryptionPassword.isBlank() || encryptionSalt.isBlank()) {
            throw unavailable();
        }
    }

    public TokenResponse exchange(String code) {
        var form = credentials();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        try {
            TokenResponse response = client.post().uri("/auth/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(TokenResponse.class);
            if (response == null || response.id_token() == null || response.refresh_token() == null) throw unavailable();
            return response;
        } catch (HttpClientErrorException exception) {
            // Do not log the response: it can contain credentials.
            throw new AppleSignInException(HttpStatus.UNAUTHORIZED, "Apple authorization expired. Please try again.");
        } catch (AppleSignInException exception) { throw exception;
        } catch (RuntimeException exception) { throw unavailable(); }
    }

    public String protect(String token) { return encryptor().encrypt(token); }

    public void revoke(String encryptedRefreshToken) {
        if (encryptedRefreshToken == null) return;
        try {
            var form = credentials();
            form.add("token", encryptor().decrypt(encryptedRefreshToken));
            form.add("token_type_hint", "refresh_token");
            client.post().uri("/auth/revoke").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().toBodilessEntity();
        } catch (RuntimeException exception) { throw unavailable(); }
    }

    private TextEncryptor encryptor() {
        requireConfigured();
        return Encryptors.delux(encryptionPassword, encryptionSalt);
    }

    private LinkedMultiValueMap<String, String> credentials() {
        requireConfigured();
        var form = new LinkedMultiValueMap<String, String>();
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret());
        return form;
    }

    private String clientSecret() {
        try {
            String pem = Files.readString(Path.of(keyPath)).replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "").replaceAll("\\s", "");
            ECPrivateKey key = (ECPrivateKey) KeyFactory.getInstance("EC")
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
            Instant now = Instant.now();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(keyId)
                    .type(JOSEObjectType.JWT).build(), new JWTClaimsSet.Builder().issuer(teamId)
                    .subject(clientId).audience("https://appleid.apple.com")
                    .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(300))).build());
            jwt.sign(new ECDSASigner(key));
            return jwt.serialize();
        } catch (Exception exception) { throw unavailable(); }
    }

    private AppleSignInException unavailable() {
        return new AppleSignInException(HttpStatus.SERVICE_UNAVAILABLE,
                "Apple sign-in is temporarily unavailable. Please try again later.");
    }

    public record TokenResponse(String id_token, String refresh_token) {}
}
