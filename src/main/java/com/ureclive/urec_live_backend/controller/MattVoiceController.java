package com.ureclive.urec_live_backend.controller;

import java.time.Duration;
import java.security.Principal;
import com.ureclive.urec_live_backend.service.AiUsageLimits;
import com.ureclive.urec_live_backend.service.GuestAiService;
import com.ureclive.urec_live_backend.repository.UserRepository;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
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
    private final String guestAgent;
    private final AiUsageLimits limits;
    private final UserRepository users;

    public MattVoiceController(@Value("${ELEVENLABS_API_KEY:}") String key,
                               @Value("${ELEVENLABS_AGENT_ID:}") String agent,
                               @Value("${ELEVENLABS_GUEST_AGENT_ID:}") String guestAgent, AiUsageLimits limits, UserRepository users) {
        this.key = key;
        this.agent = agent;
        this.guestAgent = guestAgent;
        this.limits = limits;
        this.users = users;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(8));
        provider = RestClient.builder().baseUrl("https://api.elevenlabs.io")
                .requestFactory(factory).build();
    }

    public record VoiceToken(String token) {}
    private record ProviderToken(String token, @JsonProperty("conversation_id") String conversationId) {}
    private record ConversationStatus(String status) {}

    @PostMapping("/api/matt/voice-token")
    @Transactional
    public ResponseEntity<VoiceToken> token(Principal account) {
        var user = users.lockByUsername(account.getName()).orElseThrow();
        if (user.getActiveMattConversation() != null && conversationActive(user.getActiveMattConversation()))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Matt is already active");
        limits.voice(account.getName());
        var token = issueToken(agent);
        if (token.conversationId() == null || token.conversationId().isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Voice authorization unavailable");
        user.setActiveMattConversation(token.conversationId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new VoiceToken(token.token()));
    }

    private boolean conversationActive(String conversationId) {
        try {
            var response = provider.get().uri("/v1/convai/conversations/{id}", conversationId)
                    .header("xi-api-key", key).retrieve().body(ConversationStatus.class);
            return response == null || response.status() == null
                    || !java.util.Set.of("done", "failed", "processing").contains(response.status());
        } catch (HttpClientErrorException.NotFound ignored) {
            return false;
        } catch (RestClientException ignored) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not check the active Matt session");
        }
    }

    String guestToken() {
        if (guestAgent.isBlank() || key.isBlank() || guestAgent.equals(agent))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Guest Matt requires a dedicated agent");
        try {
            var config = provider.get().uri("/v1/convai/agents/{id}", guestAgent)
                    .header("xi-api-key", key).retrieve().body(JsonNode.class);
            if (config == null || !config.at("/platform_settings/auth/enable_auth").asBoolean()
                    || config.at("/conversation_config/conversation/max_duration_seconds").asInt() != GuestAiService.MATT_SECONDS
                    || config.at("/platform_settings/overrides/conversation_config_override/conversation/max_duration_seconds").asBoolean())
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Guest Matt requires authenticated calls and a fixed ten-minute limit");
        } catch (RestClientException ignored) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not verify the preview agent");
        }
        return issueToken(guestAgent).token();
    }

    private ProviderToken issueToken(String agentId) {
        if (key.isBlank() || agentId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Matt voice is not configured");
        }
        try {
            ProviderToken token = provider.get().uri(uri -> uri.path("/v1/convai/conversation/token")
                    .queryParam("agent_id", agentId).build()).header("xi-api-key", key)
                    .retrieve().body(ProviderToken.class);
            if (token != null && token.token() != null && !token.token().isBlank()) {
                return token;
            }
        } catch (RestClientException ignored) {
            // Provider diagnostics may contain sensitive information.
        }
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Voice authorization unavailable");
    }
}
