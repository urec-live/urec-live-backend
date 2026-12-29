package com.ureclive.urec_live_backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ureclive.urec_live_backend.repository.UserRepository;
import com.ureclive.urec_live_backend.security.AppleIdTokenVerifier;
import com.ureclive.urec_live_backend.security.AppleIdTokenVerifier.AppleProfile;
import com.ureclive.urec_live_backend.service.AppleTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;

class AppleAuthApiTest extends ApiIntegrationTestSupport {
    @MockBean private AppleIdTokenVerifier verifier;
    @MockBean private AppleTokenService appleTokens;
    @Autowired private UserRepository users;

    @BeforeEach void tokens() {
        when(appleTokens.exchange(anyString())).thenReturn(new AppleTokenService.TokenResponse("exchanged", "private-refresh-token"));
        when(appleTokens.protect("private-refresh-token")).thenReturn("encrypted-refresh-token");
    }

    private String nonce() throws Exception {
        var result = mvc.perform(post("/api/auth/apple/challenge")).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("nonce").asText();
    }

    @Test void createsRepeatSignsInWithoutEmailAndRevokesOnDeletion() throws Exception {
        String nonce = nonce();
        when(verifier.verify(anyString(), anyString())).thenReturn(new AppleProfile("apple-integration", "relay@privaterelay.appleid.com"));
        var body = fields("idToken", "first", "authorizationCode", "code", "nonce", nonce);
        var first = mvc.perform(json(post("/api/auth/apple"), body)).andExpect(status().isOk()).andReturn();
        var response = objectMapper.readTree(first.getResponse().getContentAsString());
        assertThat(response.get("accountCreated").asBoolean()).isTrue();
        assertThat(response.get("accessToken").asText()).isNotBlank();
        assertThat(users.findByAppleSubject("apple-integration").orElseThrow().getAppleRefreshToken()).isEqualTo("encrypted-refresh-token");
        assertThat(first.getResponse().getContentAsString()).doesNotContain("private-refresh-token", "encrypted-refresh-token");
        mvc.perform(json(post("/api/auth/apple"), body)).andExpect(status().isUnauthorized());
        when(verifier.verify(anyString(), anyString())).thenReturn(new AppleProfile("apple-integration", null));
        body.put("nonce", nonce());
        var repeated = mvc.perform(json(post("/api/auth/apple"), body)).andExpect(status().isOk()).andReturn();
        assertThat(objectMapper.readTree(repeated.getResponse().getContentAsString()).get("username").asText()).isEqualTo(response.get("username").asText());
        mvc.perform(json(delete("/api/auth/account").header("Authorization", bearer(response.get("accessToken").asText())), fields("confirmation", "DELETE")))
                .andExpect(status().isNoContent());
        verify(appleTokens).revoke("encrypted-refresh-token");
        assertThat(users.findByAppleSubject("apple-integration")).isEmpty();
    }

    @Test void doesNotSilentlyLinkAnExistingEmailAndRejectsMissingFields() throws Exception {
        tokenFor("apple-existing", "USER");
        when(verifier.verify(anyString(), anyString())).thenReturn(new AppleProfile("new-subject", "apple-existing@example.com"));
        mvc.perform(json(post("/api/auth/apple"), fields("idToken", "token", "authorizationCode", "code", "nonce", nonce())))
                .andExpect(status().isConflict());
        verify(appleTokens, never()).exchange(anyString());
        mvc.perform(json(post("/api/auth/apple"), fields("idToken", "token"))).andExpect(status().isBadRequest());
    }

    @Test void rejectsMismatchedCodeIdentityAndDisabledAccounts() throws Exception {
        when(verifier.verify(eq("token"), anyString())).thenReturn(new AppleProfile("expected", "expected@example.com"));
        when(verifier.verify(eq("exchanged"), anyString())).thenReturn(new AppleProfile("different", "different@example.com"));
        mvc.perform(json(post("/api/auth/apple"), fields("idToken", "token", "authorizationCode", "code", "nonce", nonce())))
                .andExpect(status().isUnauthorized());
        assertThat(users.findByAppleSubject("expected")).isEmpty();
        tokenFor("apple-disabled", "USER");
        var disabled = users.findByUsername("apple-disabled").orElseThrow();
        disabled.setAppleSubject("disabled-subject"); disabled.setEnabled(false); users.save(disabled);
        when(verifier.verify(anyString(), anyString())).thenReturn(new AppleProfile("disabled-subject", null));
        mvc.perform(json(post("/api/auth/apple"), fields("idToken", "token", "authorizationCode", "code", "nonce", nonce())))
                .andExpect(status().isUnauthorized());
    }
}
