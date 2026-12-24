package com.ureclive.urec_live_backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The day's workout API: the "session live" state, the session count, Resume, and Reset. */
class WorkoutDaySessionIntegrationTest extends ApiIntegrationTestSupport {
    private static final String API = "/api/day-sessions/me";
    private static final long HOUR = 60 * 60 * 1000L;
    @Autowired private JdbcTemplate jdbc;

    private static Map<String, Object> workout(LocalDate date, String status, long startedAt) {
        return fields(
                "workoutDate", date.toString(),
                "dayOfWeek", date.getDayOfWeek().getValue(),
                "status", status,
                "startedAt", startedAt,
                "timerElapsedMs", 0,
                "timerRunningSince", startedAt,
                "draft", "{\"blocks\":[]}",
                "updatedAt", startedAt);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private ResultActions deleteAs(String token, String clientId) throws Exception {
        return mvc.perform(delete(API + "/" + clientId).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private static Map<String, Object> historyRow(String clientSessionId, Map<?, ?>... sets) {
        long now = System.currentTimeMillis();
        return fields(
                "exerciseName", "Bench Press",
                "muscleGroup", "Chest",
                "startTime", now - 60_000,
                "endTime", now,
                "durationSeconds", 60,
                "clientSessionId", clientSessionId,
                "setDetails", List.of(sets));
    }

    private static Map<String, Object> set(int reps, double weightLbs) {
        return Map.of("reps", reps, "weightLbs", weightLbs);
    }

    private void saveHistory(String token, String clientSessionId) throws Exception {
        mvc.perform(json(post("/api/sessions").header(HttpHeaders.AUTHORIZATION, bearer(token)),
                        historyRow(clientSessionId, set(5, 100))))
                .andExpect(status().isCreated());
    }

    @Test
    void startKeepsTheWorkoutLiveAndFinishStopsItWithoutChangingTheCount() throws Exception {
        String token = tokenFor("day-session-start", "ROLE_USER");
        long now = System.currentTimeMillis();
        putJsonAs(token, API + "/day-start", workout(today(), "LIVE", now))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.live").value(true))
                .andExpect(jsonPath("$.editing").value(false))
                .andExpect(jsonPath("$.finishBy").value(now + 12 * HOUR));
        getAs(token, API + "?from=" + today().minusDays(6) + "&to=" + today().plusDays(1))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].clientId").value("day-start"))
                .andExpect(jsonPath("$[0].draft").value("{\"blocks\":[]}"));
        getAs(token, API + "/count").andExpect(jsonPath("$.sessionCount").value(1));

        Map<String, Object> finished = workout(today(), "COMPLETE", now);
        finished.put("finishedAt", now + 60_000);
        finished.put("timerElapsedMs", 60_000);
        finished.put("updatedAt", now + 60_000);
        putJsonAs(token, API + "/day-start", finished)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.live").value(false))
                .andExpect(jsonPath("$.finishedAt").value(now + 60_000))
                .andExpect(jsonPath("$.timerElapsedMs").value(60_000))
                .andExpect(jsonPath("$.timerRunningSince").value(nullValue()));
        getAs(token, API + "/count").andExpect(jsonPath("$.sessionCount").value(1));
        // Workouts are private
        getAs(tokenFor("day-session-other", "ROLE_USER"), API + "/count")
                .andExpect(jsonPath("$.sessionCount").value(0));
    }

    @Test
    void onlyOneWorkoutIsLiveAtATimeAndADayHoldsOneWorkout() throws Exception {
        String token = tokenFor("day-session-one-live", "ROLE_USER");
        long now = System.currentTimeMillis();
        putJsonAs(token, API + "/first", workout(today(), "LIVE", now)).andExpect(status().isOk());
        putJsonAs(token, API + "/second", workout(today().minusDays(1), "LIVE", now))
                .andExpect(status().isConflict());
        putJsonAs(token, API + "/same-day", workout(today(), "COMPLETE", now))
                .andExpect(status().isConflict());

        Map<String, Object> finished = workout(today(), "COMPLETE", now);
        finished.put("updatedAt", now + 1);
        putJsonAs(token, API + "/first", finished).andExpect(status().isOk());
        putJsonAs(token, API + "/second", workout(today().minusDays(1), "LIVE", now))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.live").value(true));
    }

    @Test
    void aWorkoutStopsBeingLiveTwelveHoursAfterItStarted() throws Exception {
        String token = tokenFor("day-session-expired", "ROLE_USER");
        long thirteenHoursAgo = System.currentTimeMillis() - 13 * HOUR;
        putJsonAs(token, API + "/forgotten", workout(today().minusDays(2), "LIVE", thirteenHoursAgo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.live").value(false));
        // The forgotten one no longer blocks a new start
        putJsonAs(token, API + "/next", workout(today(), "LIVE", System.currentTimeMillis()))
                .andExpect(status().isOk());
    }

    @Test
    void resetDeletesTheWorkoutAndOnlyItsOwnHistory() throws Exception {
        String alice = tokenFor("day-session-reset-alice", "ROLE_USER");
        String bob = tokenFor("day-session-reset-bob", "ROLE_USER");
        putJsonAs(alice, API + "/reset-me", workout(today(), "LIVE", System.currentTimeMillis()))
                .andExpect(status().isOk());
        saveHistory(alice, "reset-me-1");
        saveHistory(alice, "reset-me-2");
        saveHistory(alice, "reset-meX-1");

        // Someone else resetting a workout with the same id touches nothing of Alice's
        deleteAs(bob, "reset-me").andExpect(status().isNoContent());
        getAs(alice, API + "/count").andExpect(jsonPath("$.sessionCount").value(1));
        assertThat(historyCount("day-session-reset-alice", "reset-me-%")).isEqualTo(2);
        saveHistory(bob, "reset-me-1");

        deleteAs(alice, "reset-me").andExpect(status().isNoContent());
        getAs(alice, API + "?from=" + today().minusDays(1) + "&to=" + today().plusDays(1))
                .andExpect(jsonPath("$", hasSize(0)));
        getAs(alice, API + "/count").andExpect(jsonPath("$.sessionCount").value(0));
        assertThat(historyCount("day-session-reset-alice", "reset-me-%")).isZero();
        // Another workout whose id merely starts the same way stays
        assertThat(historyCount("day-session-reset-alice", "reset-meX-1")).isEqualTo(1);
        assertThat(historyCount("day-session-reset-bob", "reset-me-%")).isEqualTo(1);
        // Resetting again is harmless
        deleteAs(alice, "reset-me").andExpect(status().isNoContent());
    }

    private int historyCount(String username, String clientSessionIdPattern) {
        return jdbc.queryForObject("""
                select count(*) from workout_sessions ws join users u on u.id = ws.user_id
                where u.username = ? and ws.client_session_id like ?""",
                Integer.class, username, clientSessionIdPattern);
    }

    private int setCount(String username, String clientSessionId) {
        return jdbc.queryForObject("""
                select count(*) from workout_sets s join workout_sessions ws on ws.id = s.session_id
                join users u on u.id = ws.user_id where u.username = ? and ws.client_session_id = ?""",
                Integer.class, username, clientSessionId);
    }

    @Test
    void resumeMakesAFinishedWorkoutLiveAgainForTwelveHoursFromTheResume() throws Exception {
        String token = tokenFor("day-session-resume", "ROLE_USER");
        long now = System.currentTimeMillis();
        long startedAt = now - 13 * HOUR;
        LocalDate yesterday = today().minusDays(1);
        Map<String, Object> finished = workout(yesterday, "COMPLETE", startedAt);
        finished.put("finishedAt", startedAt + HOUR);
        putJsonAs(token, API + "/resumed", finished).andExpect(status().isOk());

        Map<String, Object> resumed = workout(yesterday, "LIVE", startedAt);
        resumed.put("resumedAt", now);
        resumed.put("timerElapsedMs", HOUR);
        resumed.put("timerRunningSince", now);
        resumed.put("updatedAt", now);
        putJsonAs(token, API + "/resumed", resumed)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.live").value(true))
                .andExpect(jsonPath("$.startedAt").value(startedAt))
                .andExpect(jsonPath("$.resumedAt").value(now))
                .andExpect(jsonPath("$.finishBy").value(now + 12 * HOUR))
                .andExpect(jsonPath("$.finishedAt").value(nullValue()))
                .andExpect(jsonPath("$.timerElapsedMs").value(HOUR));
        // Still the same workout: the count stays at one, and it's the live one
        getAs(token, API + "/count").andExpect(jsonPath("$.sessionCount").value(1));
        putJsonAs(token, API + "/another", workout(today(), "LIVE", now)).andExpect(status().isConflict());

        // A resume from before the start, or from the future, is refused
        Map<String, Object> beforeStart = new HashMap<>(resumed);
        beforeStart.put("resumedAt", startedAt - 1);
        beforeStart.put("updatedAt", now + 1);
        putJsonAs(token, API + "/resumed", beforeStart).andExpect(status().isBadRequest());
        Map<String, Object> future = new HashMap<>(resumed);
        future.put("resumedAt", now + HOUR);
        future.put("updatedAt", now + 1);
        putJsonAs(token, API + "/resumed", future).andExpect(status().isBadRequest());
    }

    @Test
    void finishingAfterResumeSwapsTheWorkoutsHistoryRowsInOneGo() throws Exception {
        String alice = tokenFor("day-session-swap-alice", "ROLE_USER");
        String bob = tokenFor("day-session-swap-bob", "ROLE_USER");
        saveHistory(alice, "swap-me-plan-1");
        saveHistory(alice, "swap-me-plan-2");
        saveHistory(alice, "swap-meX-plan-1");
        saveHistory(bob, "swap-me-plan-1");

        // The first exercise got a second set, the second was removed, and one was added
        putJsonAs(alice, API + "/swap-me/history", List.of(
                        historyRow("swap-me-plan-1", set(5, 100), set(5, 105)),
                        historyRow("swap-me-added-9", set(8, 50))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        assertThat(historyCount("day-session-swap-alice", "swap-me-%")).isEqualTo(2);
        assertThat(setCount("day-session-swap-alice", "swap-me-plan-1")).isEqualTo(2);
        assertThat(historyCount("day-session-swap-alice", "swap-me-plan-2")).isZero();
        assertThat(setCount("day-session-swap-alice", "swap-me-added-9")).isEqualTo(1);
        // Another workout whose id merely starts the same way, and other members, keep theirs
        assertThat(historyCount("day-session-swap-alice", "swap-meX-plan-1")).isEqualTo(1);
        assertThat(setCount("day-session-swap-bob", "swap-me-plan-1")).isEqualTo(1);

        // One bad row refuses the lot, and the rows stay as they were
        putJsonAs(alice, API + "/swap-me/history", List.of(
                        historyRow("swap-me-plan-1", set(5, 100)),
                        historyRow("swap-me-added-9", set(-1, 50))))
                .andExpect(status().isBadRequest());
        // Only this workout's rows can be sent, each once
        putJsonAs(alice, API + "/swap-me/history", List.of(historyRow("swap-meX-plan-1", set(5, 100))))
                .andExpect(status().isBadRequest());
        putJsonAs(alice, API + "/swap-me/history", List.of(historyRow("swap-me-", set(5, 100))))
                .andExpect(status().isBadRequest());
        putJsonAs(alice, API + "/swap-me/history", List.of(
                        historyRow("swap-me-plan-1", set(5, 100)), historyRow("swap-me-plan-1", set(6, 100))))
                .andExpect(status().isBadRequest());
        assertThat(historyCount("day-session-swap-alice", "swap-me-%")).isEqualTo(2);
        assertThat(setCount("day-session-swap-alice", "swap-me-plan-1")).isEqualTo(2);
        assertThat(historyCount("day-session-swap-alice", "swap-meX-plan-1")).isEqualTo(1);

        // Nothing left to save (every set was deleted after resuming) takes the workout out of History
        putJsonAs(alice, API + "/swap-me/history", List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        assertThat(historyCount("day-session-swap-alice", "swap-me-%")).isZero();
        putJsonAs(null, API + "/swap-me/history", List.of()).andExpect(status().isUnauthorized());
    }

    @Test
    void anOlderCopyArrivingLateNeverOverwritesANewerOne() throws Exception {
        String token = tokenFor("day-session-order", "ROLE_USER");
        long now = System.currentTimeMillis();
        Map<String, Object> newer = workout(today(), "LIVE", now);
        newer.put("draft", "newer");
        newer.put("updatedAt", now + 5_000);
        putJsonAs(token, API + "/ordered", newer).andExpect(status().isOk());
        Map<String, Object> older = workout(today(), "LIVE", now);
        older.put("draft", "older");
        putJsonAs(token, API + "/ordered", older)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft").value("newer"));
    }

    @Test
    void rejectsInvalidWorkoutsAndKeepsTheEditingStateDormant() throws Exception {
        String token = tokenFor("day-session-invalid", "ROLE_USER");
        long now = System.currentTimeMillis();
        putJsonAs(token, API + "/not ok!", workout(today(), "LIVE", now)).andExpect(status().isBadRequest());

        Map<String, Object> wrongDay = workout(today(), "LIVE", now);
        wrongDay.put("dayOfWeek", today().getDayOfWeek().getValue() % 7 + 1);
        putJsonAs(token, API + "/wrong-day", wrongDay).andExpect(status().isBadRequest());

        putJsonAs(token, API + "/editing", workout(today(), "EDITING", now)).andExpect(status().isBadRequest());
        putJsonAs(token, API + "/paused", workout(today(), "PAUSED", now)).andExpect(status().isBadRequest());

        Map<String, Object> early = workout(today(), "COMPLETE", now);
        early.put("finishedAt", now - 1);
        putJsonAs(token, API + "/early", early).andExpect(status().isBadRequest());

        Map<String, Object> huge = workout(today(), "LIVE", now);
        huge.put("draft", "x".repeat(200_001));
        putJsonAs(token, API + "/huge", huge).andExpect(status().isBadRequest());

        getAs(token, API + "?from=" + today() + "&to=" + today().minusDays(1)).andExpect(status().isBadRequest());
        getAs(token, API + "?from=" + today().minusDays(63) + "&to=" + today()).andExpect(status().isBadRequest());
        getAs(token, API + "/count").andExpect(jsonPath("$.sessionCount").value(0));
        putJsonAs(null, API + "/signed-out", workout(today(), "LIVE", now)).andExpect(status().isUnauthorized());
        mvc.perform(get(API + "/count")).andExpect(status().isUnauthorized());
    }
}
