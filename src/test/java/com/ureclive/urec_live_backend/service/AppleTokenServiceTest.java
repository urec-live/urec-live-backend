package com.ureclive.urec_live_backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Map;
import com.nimbusds.jwt.SignedJWT;
import com.ureclive.urec_live_backend.security.AppleSignInException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AppleTokenServiceTest {
    @TempDir Path directory;
    private AppleTokenService service;
    private MockRestServiceServer server;

    @BeforeEach void setup() throws Exception {
        var generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        var key = generator.generateKeyPair();
        Path file = directory.resolve("test.p8");
        Files.writeString(file, "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(key.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n");
        var builder = RestClient.builder().baseUrl("https://appleid.apple.com");
        server = MockRestServiceServer.bindTo(builder).build();
        service = new AppleTokenService("urec-client", "test-team", "test-key", file.toString(),
                "test-only-encryption-password", "0123456789abcdef0123456789abcdef", builder.build());
    }

    @Test void exchangesCodeUsingServerSignedClientSecret() {
        server.expect(requestTo("https://appleid.apple.com/auth/token")).andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of("client_id", "urec-client", "grant_type", "authorization_code", "code", "one-use-code")))
                .andExpect(request -> {
                    String body = ((org.springframework.mock.http.client.MockClientHttpRequest) request).getBodyAsString();
                    String encoded = java.util.Arrays.stream(body.split("&")).filter(part -> part.startsWith("client_secret=")).findFirst().orElseThrow().substring(14);
                    try {
                        var jwt = SignedJWT.parse(java.net.URLDecoder.decode(encoded, java.nio.charset.StandardCharsets.UTF_8));
                        assertThat(jwt.getHeader().getKeyID()).isEqualTo("test-key");
                        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("test-team");
                        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("urec-client");
                        assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("https://appleid.apple.com");
                    } catch (java.text.ParseException exception) { throw new AssertionError(exception); }
                })
                .andRespond(withSuccess("{\"id_token\":\"identity\",\"refresh_token\":\"refresh-secret\"}", MediaType.APPLICATION_JSON));
        assertThat(service.exchange("one-use-code")).isEqualTo(new AppleTokenService.TokenResponse("identity", "refresh-secret"));
        server.verify();
    }

    @Test void encryptsStoredRefreshTokensAndDecryptsOnlyForRevocation() {
        String first = service.protect("refresh-secret");
        assertThat(first).doesNotContain("refresh-secret").isNotEqualTo(service.protect("refresh-secret"));
        server.expect(requestTo("https://appleid.apple.com/auth/revoke"))
                .andExpect(content().formDataContains(Map.of("token", "refresh-secret", "token_type_hint", "refresh_token", "client_id", "urec-client")))
                .andRespond(withSuccess());
        service.revoke(first);
        server.verify();
    }

    @Test void rejectedCodeAndFailedRevocationNeverLookSuccessful() {
        server.expect(requestTo("https://appleid.apple.com/auth/token")).andRespond(withBadRequest());
        assertThat(assertThrows(AppleSignInException.class, () -> service.exchange("bad-code")).getStatusCode().value()).isEqualTo(401);
        server.verify();
        server.reset();
        server.expect(requestTo("https://appleid.apple.com/auth/revoke")).andRespond(withServerError());
        assertThat(assertThrows(AppleSignInException.class, () -> service.revoke(service.protect("refresh"))).getStatusCode().value()).isEqualTo(503);
        server.verify();
    }
}
