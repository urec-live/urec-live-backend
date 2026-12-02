package com.ureclive.urec_live_backend.controller;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class MattVoiceController {
    private final RestClient provider;
    private final String key;
    private final String agent;

    public MattVoiceController(@Value("${ELEVENLABS_API_KEY:}") String key,
                               @Value("${ELEVENLABS_AGENT_ID:}") String agent) {
        this.key = key;
        this.agent = agent;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(8));
        provider = RestClient.builder().baseUrl("https://api.elevenlabs.io")
                .requestFactory(factory).build();
    }

    public record VoiceToken(String token) {}

    @PostMapping("/api/matt/voice-token")
    public ResponseEntity<VoiceToken> token() {
        if (key.isBlank() || agent.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Matt voice is not configured");
        }
        try {
            VoiceToken token = provider.get().uri(uri -> uri.path("/v1/convai/conversation/token")
                    .queryParam("agent_id", agent).build()).header("xi-api-key", key)
                    .retrieve().body(VoiceToken.class);
            if (token != null && token.token() != null && !token.token().isBlank()) {
                return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(token);
            }
        } catch (RestClientException ignored) {
            // Provider diagnostics may contain sensitive information.
        }
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Voice authorization unavailable");
    }
}
