package com.ureclive.urec_live_backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ureclive.urec_live_backend.rag.UrecChatService;
import com.ureclive.urec_live_backend.service.AiContentReportService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/** Guests trying the AI preview can report its answers. Same set-up as GuestAiIntegrationTest, so they share a context. */
@TestPropertySource(properties = "app.guest-ai.enabled=true")
class AiContentReportGuestTest extends ApiIntegrationTestSupport {
    private static final String REPORTS = "/api/ai/reports";

    @MockBean UrecChatService chat;
    @SpyBean MattVoiceController matt;
    @Autowired private JdbcTemplate jdbc;

    private String guest() throws Exception {
        var result = mvc.perform(post("/api/guest/ai/session")).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private static Map<String, Object> report(String content) {
        return fields("source", "ASSISTANT", "reason", "INAPPROPRIATE", "prompt", "Best warm-up?", "content", content);
    }

    @Test
    void savesAGuestsReportWithoutStoringTheirToken() throws Exception {
        String token = guest();

        mvc.perform(json(post(REPORTS), report("A guest's bad preview answer")).header("X-Guest-Token", token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.guest").value(true))
                .andExpect(jsonPath("$.reporterUsername").doesNotExist())
                .andExpect(jsonPath("$.prompt").value("Best warm-up?"));

        var row = jdbc.queryForMap("select * from ai_content_reports where content = ?", "A guest's bad preview answer");
        assertThat(row.get("reporter_username")).isNull();
        assertThat((String) row.get("guest_hash")).hasSize(64).isNotEqualTo(token);
    }

    @Test
    void refusesUnknownGuestTokens() throws Exception {
        mvc.perform(json(post(REPORTS), report("No such guest")).header("X-Guest-Token", "short"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_GUEST_TOKEN"));
        mvc.perform(json(post(REPORTS), report("No such guest")).header("X-Guest-Token", "A".repeat(43)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_GUEST_TOKEN"));
        assertThat(jdbc.queryForObject("select count(*) from ai_content_reports where content = ?", Long.class, "No such guest"))
                .isZero();
    }

    @Test
    void limitsEachGuestPerHour() throws Exception {
        String token = guest();
        for (int i = 0; i < AiContentReportService.HOURLY_LIMIT; i++) {
            mvc.perform(json(post(REPORTS), report("Guest flood " + i)).header("X-Guest-Token", token))
                    .andExpect(status().isCreated());
        }
        mvc.perform(json(post(REPORTS), report("Guest flood, one more")).header("X-Guest-Token", token))
                .andExpect(status().isTooManyRequests());
        mvc.perform(json(post(REPORTS), report("Another guest")).header("X-Guest-Token", guest()))
                .andExpect(status().isCreated());
    }

    @Test
    void aSignedInMemberReportsAsThemselvesEvenWithAGuestToken() throws Exception {
        String member = tokenFor("ai-report-member-and-guest", "USER");

        mvc.perform(json(post(REPORTS), report("Member with a leftover guest token"))
                        .header("Authorization", bearer(member)).header("X-Guest-Token", guest()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.guest").value(false))
                .andExpect(jsonPath("$.reporterUsername").value("ai-report-member-and-guest"));
    }
}
