package com.ureclive.urec_live_backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ureclive.urec_live_backend.entity.ChatMedia;
import com.ureclive.urec_live_backend.repository.ChatMediaRepository;
import com.ureclive.urec_live_backend.service.AccountMediaDeletionJob;
import com.ureclive.urec_live_backend.service.LocalDiskMediaStorage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

class AccountDeletionApiTest extends ApiIntegrationTestSupport {
    private static final String ENDPOINT = "/api/auth/account";
    private static final String CONFIRM = "{\"confirmation\":\"DELETE\"}";
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ChatMediaRepository media;
    @Autowired private LocalDiskMediaStorage storage;
    @Autowired private AccountMediaDeletionJob cleanup;

    @Test
    void deletesOnlyTheConfirmedAccountAndRejectsItsOldTokensAfterReregistration() throws Exception {
        String username = "delete-api-member";
        String credentials = """
                {"username":"delete-api-member","email":"delete-api@example.com","password":"delete-test-password"}
                """;
        var registered = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(credentials)).andExpect(status().isCreated()).andReturn();
        var tokens = objectMapper.readTree(registered.getResponse().getContentAsString());
        String token = tokens.get("accessToken").asText();
        String refresh = objectMapper.writeValueAsString(fields("refreshToken", tokens.get("refreshToken").asText()));
        String otherToken = tokenFor("delete-api-other-member", "USER");
        String key = "chat-media/account-deletion-test.jpg";
        storage.put(key, new byte[]{1}, "image/jpeg");
        media.saveAndFlush(new ChatMedia(username, key, "image/jpeg", 1, 1, 1));
        var today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        putJsonAs(token, "/api/day-sessions/me/deleted-member-day", fields(
                "workoutDate", today.toString(), "dayOfWeek", today.getDayOfWeek().getValue(),
                "status", "LIVE", "startedAt", System.currentTimeMillis()))
                .andExpect(status().isOk());
        // A first split records a switch, which goes with the account
        mvc.perform(post("/api/plans").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Deleted member split\",\"days\":[]}")).andExpect(status().isCreated());
        Long accountId = jdbc.queryForObject("select id from users where username = ?", Long.class, username);
        assertThat(jdbc.queryForObject("select count(*) from plan_switches where user_id = ?", Integer.class, accountId)).isOne();
        mvc.perform(delete(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(CONFIRM))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(ENDPOINT).header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(delete(ENDPOINT).header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(CONFIRM)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from activity_log where username = ?", Integer.class, username)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from chat_media where uploader_username = ?", Integer.class, username)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from workout_day_sessions where client_id = ?", Integer.class, "deleted-member-day")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from plan_switches where user_id = ?", Integer.class, accountId)).isZero();
        cleanup.purge();
        assertThat(storage.read(key)).isEmpty();
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON).content(refresh))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(ENDPOINT).header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(CONFIRM)).andExpect(status().isUnauthorized());
        mvc.perform(delete(ENDPOINT).header("Authorization", bearer(otherToken))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
    }
}
