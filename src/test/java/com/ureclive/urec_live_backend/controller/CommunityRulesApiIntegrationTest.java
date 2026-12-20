package com.ureclive.urec_live_backend.controller;

import static com.ureclive.urec_live_backend.service.ChatPhotoFixtures.jpeg;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.dto.SendChatMessageRequest;
import com.ureclive.urec_live_backend.entity.MessageKind;
import com.ureclive.urec_live_backend.repository.CommunityMessageRepository;
import com.ureclive.urec_live_backend.repository.DirectMessageRepository;
import com.ureclive.urec_live_backend.service.CommunityRulesService;
import java.awt.Color;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.support.AbstractSubscribableChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Community rules (Google Play's UGC policy): registration needs the current version ticked, members
 * accept through /api/users/me/community-rules, and chat sends and photo uploads are refused until
 * they have.
 */
class CommunityRulesApiIntegrationTest extends ApiIntegrationTestSupport {

    private static final String RULES = "/api/users/me/community-rules";
    private static final String REGISTER = "/api/auth/register";
    private static final String UPLOAD = "/api/messaging/media";
    private static final String REQUIRED = CommunityRulesService.REQUIRED_CODE;

    @Autowired private ChatMessagingController chat;
    @Autowired @Qualifier("brokerChannel") private AbstractSubscribableChannel brokerChannel;
    @Autowired private CommunityMessageRepository communityRepo;
    @Autowired private DirectMessageRepository dmRepo;
    @Autowired private JdbcTemplate jdbc;

    private int clientIds;

    // ── Registration ───────────────────────────────────────────────────────

    @Test
    void registrationWithoutTheCurrentRulesIsRefusedAndCreatesNoAccount() throws Exception {
        for (Object version : new Object[] {null, 0, 2, "1x"}) {
            Map<String, Object> body = fields("username", "rules-reg-missing", "email", "rules-reg-missing@example.com",
                    "password", "rules-test-password");
            if (version != null) body.put("acceptedCommunityRulesVersion", version);
            ResultActions result = mvc.perform(json(post(REGISTER), body)).andExpect(status().isBadRequest());
            if (!"1x".equals(version)) {
                result.andExpect(jsonPath("$.error").value("Agree to the community rules to create an account."));
            }
        }
        assertEquals(0, count("select count(*) from users where username = 'rules-reg-missing'"));
    }

    @Test
    void registrationWithTheCurrentRulesSavesAndReturnsTheVersion() throws Exception {
        JsonNode created = body(mvc.perform(json(post(REGISTER), registration("rules-reg-ok", 1)))
                .andExpect(status().isCreated()));
        assertEquals(1, created.get("communityRulesVersion").asInt());
        assertTrue(created.get("accountCreated").asBoolean());
        assertEquals(1, count("select community_rules_version from users where username = 'rules-reg-ok'"));

        JsonNode login = body(mvc.perform(json(post("/api/auth/login"),
                fields("username", "rules-reg-ok", "password", "rules-test-password"))).andExpect(status().isOk()));
        assertEquals(1, login.get("communityRulesVersion").asInt());
        JsonNode refreshed = body(mvc.perform(json(post("/api/auth/refresh"),
                fields("refreshToken", login.get("refreshToken").asText()))).andExpect(status().isOk()));
        assertEquals(1, refreshed.get("communityRulesVersion").asInt());

        getAs(created.get("accessToken").asText(), RULES).andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedVersion").value(1))
                .andExpect(jsonPath("$.currentVersion").value(CommunityRulesService.CURRENT_VERSION))
                .andExpect(jsonPath("$.accepted").value(true));
    }

    // ── Accepting ──────────────────────────────────────────────────────────

    @Test
    void anOldAccountAcceptsOnlyTheCurrentVersion() throws Exception {
        String token = newcomer("rules-old-account");
        JsonNode login = body(mvc.perform(json(post("/api/auth/login"),
                fields("username", "rules-old-account", "password", "password"))).andExpect(status().isOk()));
        assertTrue(login.get("communityRulesVersion").isNull(), "an account from before the rules has none");
        getAs(token, RULES).andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedVersion").isEmpty())
                .andExpect(jsonPath("$.currentVersion").value(1))
                .andExpect(jsonPath("$.accepted").value(false));

        for (Object version : new Object[] {0, 2, -1}) {
            accept(token, fields("version", version)).andExpect(status().isBadRequest());
        }
        accept(token, Map.of()).andExpect(status().isBadRequest());
        assertNull(jdbc.queryForObject(
                "select community_rules_version from users where username = 'rules-old-account'", Integer.class));

        accept(token, fields("version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedVersion").value(1))
                .andExpect(jsonPath("$.accepted").value(true));
        getAs(token, RULES).andExpect(jsonPath("$.accepted").value(true));
        // Accepting again is harmless
        accept(token, fields("version", 1)).andExpect(status().isOk());
    }

    @Test
    void theRulesEndpointsNeedASignedInMember() throws Exception {
        mvc.perform(get(RULES)).andExpect(status().isUnauthorized());
        mvc.perform(json(post(RULES), fields("version", 1))).andExpect(status().isUnauthorized());
    }

    // ── Enforcement ────────────────────────────────────────────────────────

    @Test
    void communityAndDirectSendsAreRefusedUntilTheMemberAccepts() throws Exception {
        String sender = "rules-sender";
        String token = newcomer(sender);
        tokenFor("rules-recipient", "USER");

        SendChatMessageRequest community = text("before agreeing");
        assertRefused(sender, () -> chat.sendCommunity(community, as(sender)), community.getClientId());
        assertTrue(communityRepo.findFirstBySenderUsernameAndClientId(sender, community.getClientId()).isEmpty());

        SendChatMessageRequest direct = text("dm before agreeing");
        direct.setRecipient("rules-recipient");
        assertRefused(sender, () -> chat.sendDM(direct, as(sender)), direct.getClientId());
        assertTrue(dmRepo.findFirstBySenderUsernameAndClientId(sender, direct.getClientId()).isEmpty());

        accept(token, fields("version", 1)).andExpect(status().isOk());

        // The same clientIds now go through, since nothing was saved under them
        assertEquals("before agreeing",
                only(capture(() -> chat.sendCommunity(community, as(sender))), "/topic/chat.community")
                        .get("content").asText());
        assertEquals("dm before agreeing",
                only(capture(() -> chat.sendDM(direct, as(sender))), "/user/rules-recipient/queue/messages")
                        .get("content").asText());
    }

    @Test
    void aRulesVersionBumpRefusesSendsAgain() throws Exception {
        String sender = "rules-bumped";
        tokenFor(sender, "USER");
        jdbc.update("update users set community_rules_version = 0 where username = ?", sender);
        SendChatMessageRequest message = text("agreed to old rules");
        assertRefused(sender, () -> chat.sendCommunity(message, as(sender)), message.getClientId());
    }

    @Test
    void photoUploadsAreRefusedUntilTheMemberAccepts() throws Exception {
        String member = "rules-uploader";
        String token = newcomer(member);
        byte[] photo = jpeg(16, 12, Color.BLUE);

        mvc.perform(multipart(UPLOAD).file(new MockMultipartFile("file", "p.jpg", "image/jpeg", photo))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(REQUIRED))
                .andExpect(jsonPath("$.error").value("Agree to the community rules before you post in chat."));
        assertEquals(0, count("select count(*) from chat_media where uploader_username = 'rules-uploader'"));

        accept(token, fields("version", 1)).andExpect(status().isOk());
        mvc.perform(multipart(UPLOAD).file(new MockMultipartFile("file", "p.jpg", "image/jpeg", photo))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediaId").isNumber());
    }

    @Test
    void readingChatDoesNotNeedTheRules() throws Exception {
        String token = newcomer("rules-reader");
        getAs(token, "/api/messaging/community/history").andExpect(status().isOk());
        getAs(token, "/api/messaging/dm/conversations").andExpect(status().isOk());
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private record Sent(String destination, JsonNode body) {}

    private interface Action {
        void run() throws Exception;
    }

    /** A member who signed up before the rules existed (or with Google): no accepted version. */
    private String newcomer(String username) {
        String token = tokenFor(username, "USER");
        jdbc.update("update users set community_rules_version = null where username = ?", username);
        return token;
    }

    private Map<String, Object> registration(String username, Object version) {
        return fields("username", username, "email", username + "@example.com", "password", "rules-test-password",
                "acceptedCommunityRulesVersion", version);
    }

    private ResultActions accept(String token, Map<String, Object> body) throws Exception {
        return mvc.perform(json(post(RULES).header(HttpHeaders.AUTHORIZATION, bearer(token)), body));
    }

    private int count(String sql) {
        Integer value = jdbc.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }

    private JsonNode body(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private SendChatMessageRequest text(String content) {
        SendChatMessageRequest request = new SendChatMessageRequest();
        request.setClientId("rules-" + System.nanoTime() + "-" + (++clientIds));
        request.setKind(MessageKind.TEXT);
        request.setContent(content);
        return request;
    }

    private static Principal as(String username) {
        return () -> username;
    }

    /** The send reaches nothing but the sender's error queue, with the rules code and their clientId. */
    private void assertRefused(String sender, Action send, String clientId) throws Exception {
        List<Sent> sent = capture(send);
        JsonNode error = only(sent, "/user/" + sender + "/queue/errors");
        assertEquals(REQUIRED, error.get("code").asText());
        assertEquals(clientId, error.get("clientId").asText());
        assertFalse(error.get("message").asText().isBlank());
        assertEquals(1, sent.size(), "nothing but the error is sent");
    }

    private List<Sent> capture(Action action) throws Exception {
        List<Sent> sent = new CopyOnWriteArrayList<>();
        ChannelInterceptor capture = new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                String destination = SimpMessageHeaderAccessor.getDestination(message.getHeaders());
                if (destination != null
                        && (destination.equals("/topic/chat.community") || destination.startsWith("/user/"))) {
                    try {
                        sent.add(new Sent(destination, objectMapper.readTree((byte[]) message.getPayload())));
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
                return message;
            }
        };
        brokerChannel.addInterceptor(capture);
        try {
            action.run();
        } finally {
            brokerChannel.removeInterceptor(capture);
        }
        return sent;
    }

    private static JsonNode only(List<Sent> sent, String destination) {
        List<JsonNode> matching = sent.stream().filter(s -> s.destination().equals(destination)).map(Sent::body).toList();
        if (matching.size() != 1) {
            fail("expected one message to " + destination + " but got " + matching.size() + " in "
                    + sent.stream().map(Sent::destination).toList());
        }
        return matching.get(0);
    }
}
