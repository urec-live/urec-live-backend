package com.ureclive.urec_live_backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.service.AiContentReportService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

/** POST /api/ai/reports from members, the admin AI answers queue, and account deletion. Guests: AiContentReportGuestTest. */
class AiContentReportApiIntegrationTest extends ApiIntegrationTestSupport {
    private static final String REPORTS = "/api/ai/reports";
    private static final String ADMIN = "/api/admin/ai-reports";

    @Autowired private JdbcTemplate jdbc;

    private Map<String, Object> report(String source, String content) {
        return fields("source", source, "reason", "INAPPROPRIATE", "note", "Not okay",
                "prompt", "How do I squat?", "content", content);
    }

    private long fileAs(String token, Map<String, Object> body) throws Exception {
        var result = mvc.perform(json(post(REPORTS), body).header("Authorization", bearer(token)))
                .andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private List<Long> listedIds(String adminToken, String query) throws Exception {
        var result = getAs(adminToken, ADMIN + query).andExpect(status().isOk()).andReturn();
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : objectMapper.readTree(result.getResponse().getContentAsString())) ids.add(node.get("id").asLong());
        return ids;
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Test
    void savesAMembersReportWithTheAnswerAndThePrompt() throws Exception {
        String token = tokenFor("ai-report-member", "USER");

        mvc.perform(json(post(REPORTS), fields("source", "ASSISTANT", "reason", "HARASSMENT", "note", "   ",
                        "prompt", "  What should I eat?  ", "content", "  A rude answer  "))
                        .header("Authorization", bearer(token)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("ASSISTANT"))
                .andExpect(jsonPath("$.reporterUsername").value("ai-report-member"))
                .andExpect(jsonPath("$.guest").value(false))
                .andExpect(jsonPath("$.reason").value("HARASSMENT"))
                .andExpect(jsonPath("$.note").doesNotExist())
                .andExpect(jsonPath("$.prompt").value("What should I eat?"))
                .andExpect(jsonPath("$.content").value("A rude answer"))
                .andExpect(jsonPath("$.status").value("OPEN"));

        var row = jdbc.queryForMap("select * from ai_content_reports where reporter_username = ? and content = ?",
                "ai-report-member", "A rude answer");
        assertThat(row.get("guest_hash")).isNull();
        assertThat(row.get("note")).isNull();
        assertThat(row.get("reported_at")).isNotNull();
    }

    @Test
    void savesAMattReportWithoutAPrompt() throws Exception {
        String token = tokenFor("ai-report-matt", "USER");
        String turns = "You: How many sets?\nMatt: Do whatever, nobody cares.";

        mvc.perform(json(post(REPORTS), fields("source", "MATT", "reason", "OTHER", "content", turns))
                        .header("Authorization", bearer(token)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("MATT"))
                .andExpect(jsonPath("$.prompt").doesNotExist())
                .andExpect(jsonPath("$.content").value(turns));
    }

    @Test
    void refusesAReportWithNoMemberAndNoGuest() throws Exception {
        mvc.perform(json(post(REPORTS), report("ASSISTANT", "An answer")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SIGN_IN_REQUIRED"));
        // An expired or forged token isn't a member either
        mvc.perform(json(post(REPORTS), report("ASSISTANT", "An answer")).header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
        assertThat(count("select count(*) from ai_content_reports where content = ?", "An answer")).isZero();
    }

    @Test
    void refusesBlankOrOversizedFields() throws Exception {
        String token = tokenFor("ai-report-limits", "USER");
        String auth = bearer(token);
        List<Map<String, Object>> bad = List.of(
                fields("source", "ASSISTANT", "reason", "SPAM", "content", "   "),
                fields("source", "ASSISTANT", "reason", "SPAM"),
                fields("source", "ASSISTANT", "reason", "SPAM", "content", "x".repeat(4001)),
                fields("source", "ASSISTANT", "reason", "SPAM", "content", "ok", "note", "n".repeat(501)),
                fields("source", "ASSISTANT", "reason", "SPAM", "content", "ok", "prompt", "p".repeat(2001)),
                fields("reason", "SPAM", "content", "ok"),
                fields("source", "ASSISTANT", "content", "ok"),
                fields("source", "ROBOT", "reason", "SPAM", "content", "ok"),
                fields("source", "ASSISTANT", "reason", "BORING", "content", "ok"));
        for (Map<String, Object> body : bad) {
            mvc.perform(json(post(REPORTS), body).header("Authorization", auth)).andExpect(status().isBadRequest());
        }
        assertThat(count("select count(*) from ai_content_reports where reporter_username = ?", "ai-report-limits")).isZero();

        // The limits themselves are fine
        mvc.perform(json(post(REPORTS), fields("source", "ASSISTANT", "reason", "SPAM", "content", "x".repeat(4000),
                        "note", "n".repeat(500), "prompt", "p".repeat(2000))).header("Authorization", auth))
                .andExpect(status().isCreated());
    }

    @Test
    void limitsReportsPerMemberPerHour() throws Exception {
        String token = tokenFor("ai-report-flood", "USER");
        for (int i = 0; i < AiContentReportService.HOURLY_LIMIT; i++) {
            fileAs(token, report("ASSISTANT", "Flood " + i));
        }
        mvc.perform(json(post(REPORTS), report("ASSISTANT", "One too many")).header("Authorization", bearer(token)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REPORTS"));
        // Someone else isn't affected
        fileAs(tokenFor("ai-report-flood-other", "USER"), report("ASSISTANT", "Not a flood"));
    }

    @Test
    void adminsListOpenReportsOldestFirstAndResolveThem() throws Exception {
        String member = tokenFor("ai-report-queue-member", "USER");
        String admin = tokenFor("ai-report-queue-admin", "ADMIN");
        long older = fileAs(member, report("ASSISTANT", "Older answer"));
        long newer = fileAs(member, report("MATT", "Newer answer"));

        List<Long> open = listedIds(admin, "");
        assertThat(open).contains(older, newer);
        assertThat(open.indexOf(older)).isLessThan(open.indexOf(newer));
        assertThat(listedIds(admin, "?status=open")).contains(older, newer);
        getAs(admin, ADMIN).andExpect(jsonPath("$[?(@.id == " + older + ")].reporterUsername").value(hasItem("ai-report-queue-member")))
                .andExpect(jsonPath("$[?(@.id == " + older + ")].prompt").value(hasItem("How do I squat?")))
                .andExpect(jsonPath("$[?(@.id == " + older + ")].content").value(hasItem("Older answer")));
        long openBefore = objectMapper.readTree(getAs(admin, ADMIN + "/summary").andReturn().getResponse().getContentAsString())
                .get("open").asLong();

        mvc.perform(post(ADMIN + "/" + older + "/resolve").header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIONED"))
                .andExpect(jsonPath("$.resolvedBy").value("ai-report-queue-admin"))
                .andExpect(jsonPath("$.resolvedAt").exists());
        mvc.perform(json(post(ADMIN + "/" + newer + "/resolve"), fields("outcome", "DISMISSED"))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"));

        assertThat(listedIds(admin, "")).doesNotContain(older, newer);
        List<Long> resolved = listedIds(admin, "?status=RESOLVED");
        assertThat(resolved).contains(older, newer);
        // Most recently resolved first
        assertThat(resolved.indexOf(newer)).isLessThan(resolved.indexOf(older));
        assertThat(listedIds(admin, "?status=ALL")).contains(older, newer);
        getAs(admin, ADMIN + "/summary").andExpect(jsonPath("$.open").value(openBefore - 2));

        // Already resolved, missing, or an outcome that isn't a resolution
        mvc.perform(post(ADMIN + "/" + older + "/resolve").header("Authorization", bearer(admin)))
                .andExpect(status().isConflict());
        mvc.perform(post(ADMIN + "/999999999/resolve").header("Authorization", bearer(admin)))
                .andExpect(status().isNotFound());
        long third = fileAs(member, report("ASSISTANT", "Third answer"));
        mvc.perform(json(post(ADMIN + "/" + third + "/resolve"), fields("outcome", "OPEN"))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isBadRequest());
        getAs(admin, ADMIN + "?status=SOMETIMES").andExpect(status().isBadRequest());
    }

    @Test
    void keepsTheQueueToAdmins() throws Exception {
        String member = tokenFor("ai-report-nosy-member", "USER");
        long id = fileAs(member, report("ASSISTANT", "Members can't see the queue"));

        getAs(member, ADMIN).andExpect(status().isForbidden());
        getAs(member, ADMIN + "/summary").andExpect(status().isForbidden());
        mvc.perform(post(ADMIN + "/" + id + "/resolve").header("Authorization", bearer(member)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        mvc.perform(post(ADMIN + "/" + id + "/resolve")).andExpect(status().isUnauthorized());

        // ROLE_ADMIN works as well as ADMIN
        String roleAdmin = tokenFor("ai-report-role-admin", "ROLE_ADMIN");
        assertThat(listedIds(roleAdmin, "")).contains(id);
    }

    @Test
    void deletingAnAccountDeletesItsReportsAndForgetsItAsTheResolver() throws Exception {
        String leaving = tokenFor("ai-report-leaving", "USER");
        String staying = tokenFor("ai-report-staying", "USER");
        String leavingAdmin = tokenFor("ai-report-leaving-admin", "ADMIN");
        fileAs(leaving, report("ASSISTANT", "Leaving member's report"));
        fileAs(leaving, report("MATT", "Leaving member's Matt report"));
        long kept = fileAs(staying, report("ASSISTANT", "Staying member's report"));
        mvc.perform(post(ADMIN + "/" + kept + "/resolve").header("Authorization", bearer(leavingAdmin)))
                .andExpect(status().isOk());

        mvc.perform(delete("/api/auth/account").header("Authorization", bearer(leaving))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirmation\":\"DELETE\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/auth/account").header("Authorization", bearer(leavingAdmin))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirmation\":\"DELETE\"}"))
                .andExpect(status().isNoContent());

        assertThat(count("select count(*) from ai_content_reports where reporter_username = ?", "ai-report-leaving")).isZero();
        assertThat(count("select count(*) from ai_content_reports where resolved_by = ?", "ai-report-leaving-admin")).isZero();
        var keptRow = jdbc.queryForMap("select * from ai_content_reports where id = ?", kept);
        assertThat(keptRow.get("reporter_username")).isEqualTo("ai-report-staying");
        assertThat(keptRow.get("status")).isEqualTo("ACTIONED");
        assertThat(keptRow.get("resolved_by")).isNull();
        String admin = tokenFor("ai-report-other-admin", "ADMIN");
        getAs(admin, ADMIN + "?status=ALL").andExpect(jsonPath("$[*].reporterUsername").value(not(hasItem("ai-report-leaving"))));
    }
}
