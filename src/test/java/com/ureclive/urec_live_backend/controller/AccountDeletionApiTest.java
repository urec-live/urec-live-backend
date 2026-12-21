package com.ureclive.urec_live_backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ureclive.urec_live_backend.entity.ChatMedia;
import com.ureclive.urec_live_backend.repository.ChatMediaRepository;
import com.ureclive.urec_live_backend.service.AccountMediaDeletionJob;
import com.ureclive.urec_live_backend.service.LocalDiskMediaStorage;
import java.sql.PreparedStatement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

class AccountDeletionApiTest extends ApiIntegrationTestSupport {
    private static final String ENDPOINT = "/api/auth/account";
    private static final String CONFIRM = "{\"confirmation\":\"DELETE\"}";
    /** Every kind of row a member owns or takes part in, by their id and username. */
    private static final List<String> MEMBER_ROWS = List.of(
            "workout_sessions where user_id = :id",
            "workout_sets where session_id in (select id from workout_sessions where user_id = :id)",
            "workout_plans where user_id = :id",
            "day_plans where plan_id in (select id from workout_plans where user_id = :id)",
            "day_plan_items where day_plan_id in (select d.id from day_plans d join workout_plans p on d.plan_id = p.id where p.user_id = :id)",
            "member_measurements where user_id = :id",
            "member_weigh_ins where user_id = :id",
            "user_badges where user_id = :id",
            "help_requests where member_id = :id",
            "equipment_issue_reports where reporter_id = :id",
            "community_messages where sender_username = :name",
            "direct_messages where sender_username = :name or recipient_username = :name",
            "chat_message_reactions where username = :name",
            "chat_message_reports where reporter_username = :name",
            "chat_blocks where blocker_username = :name or blocked_username = :name",
            "chat_media where uploader_username = :name",
            "activity_log where username = :name");
    @Autowired private JdbcTemplate jdbc;
    @Autowired private NamedParameterJdbcTemplate named;
    @Autowired private ChatMediaRepository media;
    @Autowired private LocalDiskMediaStorage storage;
    @Autowired private AccountMediaDeletionJob cleanup;

    @Test
    void deletingFromTheAppRemovesAllOfTheMembersDataAndNoOneElses() throws Exception {
        deletesAllOfAAndNoneOfB("wipe-app", false);
    }

    @Test
    void staffDeletingFromTheAdminSiteRemovesAllOfTheMembersDataAndNoOneElses() throws Exception {
        deletesAllOfAAndNoneOfB("wipe-admin", true);
    }

    private void deletesAllOfAAndNoneOfB(String prefix, boolean byAdmin) throws Exception {
        String a = prefix + "-a", b = prefix + "-b";
        String tokenA = tokenFor(a, "USER");
        tokenFor(b, "USER");
        long idA = idOf(a), idB = idOf(b);
        long machine = machine(prefix.toUpperCase(), "Deletion test bench", false).getId();
        long messageOfB = seedOwnData(idB, b, machine);
        Map<String, Integer> rowsOfB = rows(idB, b);
        long messageOfA = seedOwnData(idA, a, machine);
        // A and B take part in each other's chat; all of it goes with A.
        long photoToA = media.saveAndFlush(new ChatMedia(b, "chat-media/" + b + "-to-a.jpg", "image/jpeg", 1, 1, 1)).getId();
        storage.put("chat-media/" + b + "-to-a.jpg", new byte[]{1}, "image/jpeg");
        jdbc.update("insert into direct_messages (sender_username, recipient_username, content, sent_at, read) values (?, ?, 'hi', current_timestamp, false)", a, b);
        jdbc.update("insert into direct_messages (sender_username, recipient_username, content, sent_at, read, media_upload_id) values (?, ?, '', current_timestamp, false, ?)", b, a, photoToA);
        jdbc.update("insert into chat_message_reactions (channel, message_id, username, emoji, created_at) values ('COMMUNITY', ?, ?, '🔥', current_timestamp)", messageOfB, a);
        jdbc.update("insert into chat_message_reactions (channel, message_id, username, emoji, created_at) values ('COMMUNITY', ?, ?, '🔥', current_timestamp)", messageOfA, b);
        jdbc.update("insert into chat_message_reports (channel, message_id, reporter_username, reason, status, reported_at) values ('COMMUNITY', ?, ?, 'SPAM', 'OPEN', current_timestamp)", messageOfB, a);
        jdbc.update("insert into chat_message_reports (channel, message_id, reporter_username, reason, status, reported_at) values ('COMMUNITY', ?, ?, 'SPAM', 'OPEN', current_timestamp)", messageOfA, b);
        jdbc.update("insert into chat_blocks (blocker_username, blocked_username) values (?, ?), (?, ?)", a, b, b, a);
        assertThat(rows(idA, a)).allSatisfy((table, count) -> assertThat(count).as(table).isPositive());

        String staff = prefix + "-staff";
        var request = byAdmin
                ? delete("/api/admin/users/" + idA).header("Authorization", bearer(tokenFor(staff, "ADMIN")))
                : delete(ENDPOINT).header("Authorization", bearer(tokenA)).contentType(MediaType.APPLICATION_JSON).content(CONFIRM);
        mvc.perform(request).andExpect(status().isNoContent());

        assertThat(rows(idA, a)).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
        assertThat(rows(idB, b)).isEqualTo(rowsOfB);
        if (byAdmin) {
            // The staff delete is still logged, under the staff member's name.
            assertThat(jdbc.queryForObject("select count(*) from activity_log where event_type = 'ADMIN_DELETE_USER' and username = ?",
                    Integer.class, staff)).isEqualTo(1);
        }
        cleanup.purge();
        assertThat(storage.read("chat-media/" + a + ".jpg")).isEmpty();
        assertThat(storage.read("chat-media/" + b + "-to-a.jpg")).isEmpty();
        assertThat(storage.read("chat-media/" + b + ".jpg")).isPresent();
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(fields("username", a, "password", "password"))))
                .andExpect(status().isUnauthorized());
    }

    /** Workouts, a plan, measurements, a badge, a help request, an issue report, an activity entry, a photo and a chat message with a reaction; returns the message's id. */
    private long seedOwnData(long id, String name, long machine) {
        long session = insert("insert into workout_sessions (user_id, muscle_group, started_at) values (?, 'Chest', current_timestamp)", id);
        jdbc.update("insert into workout_sets (session_id, set_number, reps, weight_lbs) values (?, 1, 10, 135)", session);
        long plan = insert("insert into workout_plans (user_id, name, active) values (?, 'Push', true)", id);
        long day = insert("insert into day_plans (plan_id, day_of_week) values (?, 1)", plan);
        jdbc.update("insert into day_plan_items (day_plan_id, muscle_group, target_count, sort_order) values (?, 'Chest', 1, 0)", day);
        jdbc.update("insert into member_measurements (user_id, weight_kg, height_cm) values (?, 80, 180)", id);
        jdbc.update("insert into member_weigh_ins (user_id, weighed_on, weight_kg) values (?, current_date, 80)", id);
        jdbc.update("insert into user_badges (user_id, badge_type, awarded_at) values (?, 'FIRST_WORKOUT', current_timestamp)", id);
        jdbc.update("insert into help_requests (member_id, equipment_id, status, created_at, updated_at) values (?, ?, 'REQUEST_RECEIVED', current_timestamp, current_timestamp)", id, machine);
        jdbc.update("insert into equipment_issue_reports (equipment_id, reporter_id, severity, description, status, reported_at, updated_at) values (?, ?, 'DAMAGED', 'Cable is frayed', 'REPORTED', current_timestamp, current_timestamp)", machine, id);
        jdbc.update("insert into activity_log (event_type, username, description, timestamp) values ('CHECK_IN', ?, 'Checked in', current_timestamp)", name);
        long message = insert("insert into community_messages (sender_username, content, sent_at) values (?, 'hello', current_timestamp)", name);
        jdbc.update("insert into chat_message_reactions (channel, message_id, username, emoji, created_at) values ('COMMUNITY', ?, ?, '👍', current_timestamp)", message, name);
        media.saveAndFlush(new ChatMedia(name, "chat-media/" + name + ".jpg", "image/jpeg", 1, 1, 1));
        storage.put("chat-media/" + name + ".jpg", new byte[]{1}, "image/jpeg");
        return message;
    }

    private Map<String, Integer> rows(long id, String name) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String rows : MEMBER_ROWS) {
            counts.put(rows, named.queryForObject("select count(*) from " + rows, Map.of("id", id, "name", name), Integer.class));
        }
        return counts;
    }

    private long idOf(String username) {
        return jdbc.queryForObject("select id from users where username = ?", Long.class, username);
    }

    /** Runs an insert and returns the new row's id. */
    private long insert(String sql, Object... args) {
        var key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement statement = con.prepareStatement(sql, new String[]{"id"});
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        }, key);
        return key.getKey().longValue();
    }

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
        mvc.perform(delete(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(CONFIRM))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(ENDPOINT).header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(delete(ENDPOINT).header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(CONFIRM)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from activity_log where username = ?", Integer.class, username)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from chat_media where uploader_username = ?", Integer.class, username)).isZero();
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
