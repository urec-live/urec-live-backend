package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.entity.*;
import com.ureclive.urec_live_backend.repository.*;
import com.ureclive.urec_live_backend.rag.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AssistantContextIntegrationTest extends ApiIntegrationTestSupport {
    @Autowired UserRepository users;
    @Autowired WorkoutPlanRepository plans;
    @Autowired WorkoutSessionRepository sessions;
    @Autowired ExerciseRepository exercises;
    @Autowired GymRepository gyms;
    @MockBean GroqGateway groq;
    @MockBean TavilyGateway search;
    @MockBean UrecLivePages pages;

    @Test void contextIsPrivateFreshAndHistoryIsScopedAndBounded() throws Exception {
        String a = tokenFor("personal-alex", "USER"), b = tokenFor("personal-blair", "USER");
        var alex = users.findByUsername("personal-alex").orElseThrow();
        var blair = users.findByUsername("personal-blair").orElseThrow();
        var plan = new WorkoutPlan(); plan.setUser(alex); plan.setName("Alex push pull split"); plans.save(plan);
        var custom = new Exercise("Alex private press", "Chest", null); custom.setOwnerId(alex.getId());
        exercises.save(custom);
        var hidden = new Exercise("Blair secret movement", "Chest", null); hidden.setOwnerId(blair.getId()); exercises.save(hidden);
        saved(alex, custom, Instant.now().minus(Duration.ofDays(3)), 100.0);
        saved(alex, custom, Instant.now().minus(Duration.ofDays(100)), 70.0);
        saved(blair, hidden, Instant.now().minus(Duration.ofDays(2)), 50.0);
        var response = mvc.perform(get("/api/assistant/context").param("query", "My Alex private press progress")
                .header(HttpHeaders.AUTHORIZATION, bearer(a)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        var data = objectMapper.readTree(response);
        assertThat(data.path("username").asText()).isEqualTo("personal-alex");
        assertThat(data.path("recentHistory").path("data").path("totalElements").asInt()).isEqualTo(1);
        assertThat(data.path("relevantHistory").path("data").path("totalElements").asInt()).isEqualTo(2);
        assertThat(response).contains("Alex push pull split", "Alex private press").doesNotContain("Blair secret", "password", "email", "appleRefreshToken");
        plan.setName("Alex changed split"); plans.save(plan);
        assertThat(context(a)).contains("Alex changed split");
        assertThat(context(b)).doesNotContain("Alex push", "Alex changed", "Alex private press");
        mvc.perform(get("/api/assistant/history").param("from", "2000-01-01T00:00:00Z")
                .param("to", "2099-01-01T00:00:00Z").param("exerciseId", hidden.getId().toString())
                .header(HttpHeaders.AUTHORIZATION, bearer(a))).andExpect(status().isNotFound());
        mvc.perform(get("/api/assistant/history").param("from", "2000-01-01T00:00:00Z")
                .param("to", "2099-01-01T00:00:00Z").param("size", "51")
                .header(HttpHeaders.AUTHORIZATION, bearer(a))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/assistant/context").param("query", "x".repeat(2001))
                .header(HttpHeaders.AUTHORIZATION, bearer(a))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/assistant/context")).andExpect(status().is4xxClientError());
    }

    @Test void gymSwitchAndNoDataHaveExplicitStatesAndNoOccupancy() throws Exception {
        String token = tokenFor("personal-gym-switch", "USER");
        var user = users.findByUsername("personal-gym-switch").orElseThrow();
        var other = new Gym(); other.setName("Personal other gym"); gyms.save(other);
        machine("PERSONAL-UREC", "Personal UREC Bench", false);
        var machine = new Equipment("PERSONAL-OTHER", "Personal Other Bench", "In Use", null);
        machine.setGymId(other.getId()); equipmentRepository.save(machine);
        user.setConnectedGymId(other.getId()); users.save(user);
        String context = context(token);
        assertThat(context).contains("Personal Other Bench", "Personal other gym").doesNotContain("Personal UREC Bench", "In Use");
        user.setConnectedGymId(null); users.save(user);
        var empty = objectMapper.readTree(context(token));
        assertThat(empty.path("gym").path("state").asText()).isEqualTo("missing");
        assertThat(empty.path("plan").path("state").asText()).isEqualTo("missing");
        assertThat(empty.path("recentHistory").path("data").path("sessions").isEmpty()).isTrue();
    }

    @Test void textUsesPersonalContextAndCurrentWorkoutWithoutWebSearch() throws Exception {
        String token = tokenFor("personal-text", "USER");
        var user = users.findByUsername("personal-text").orElseThrow();
        var plan = new WorkoutPlan(); plan.setUser(user); plan.setName("Text member legs split"); plans.save(plan);
        when(groq.assess(anyList(), anyLong())).thenAnswer(invocation -> {
            List<UrecChatService.Message> prompt = invocation.getArgument(0);
            assertThat(prompt.getFirst().content()).contains("Text member legs split", "Current app workout", "Live equipment availability is no longer supported", "current-test-movement");
            return objectMapper.valueToTree(Map.of("answerability", "full", "reply", "Your selected plan is Text member legs split.",
                    "evidence", List.of(Map.of("sourceId", 1, "passageIds", List.of("1.1")))));
        });
        mvc.perform(json(post("/api/chat").header(HttpHeaders.AUTHORIZATION, bearer(token)), Map.of(
                "messages", List.of(Map.of("role", "user", "content", "What is my selected split?")),
                "currentWorkout", Map.of("exerciseName", "current-test-movement"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reply").value(org.hamcrest.Matchers.containsString("legs split")));
        verifyNoInteractions(search, pages);
    }

    @Test void progressRetainsOldestBaselineWhenRecentHistoryNeedsMoreThanOnePage() throws Exception {
        String token = tokenFor("personal-baseline", "USER");
        var user = users.findByUsername("personal-baseline").orElseThrow();
        var exercise = exercises.save(new Exercise("Baseline private press", "Chest", null));
        Instant first = Instant.now().minus(Duration.ofDays(150));
        for (int i = 0; i < 35; i++) saved(user, exercise, first.plus(Duration.ofDays(i)), 40.0 + i);
        var data = objectMapper.readTree(mvc.perform(get("/api/assistant/context")
                .param("query", "My Baseline private press progress")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(data.path("relevantHistory").path("data").path("hasMore").asBoolean()).isTrue();
        assertThat(data.path("relevantHistory").path("data").path("trainingDays").asInt()).isEqualTo(35);
        assertThat(data.path("baselineHistory").path("data").path("sessions").toString())
                .contains(first.toString().substring(0, 19));
    }

    private String context(String token) throws Exception {
        return mvc.perform(get("/api/assistant/context").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
    private void saved(User user, Exercise exercise, Instant at, double weight) {
        var s = new WorkoutSession(); s.setUser(user); s.setExercise(exercise); s.setMuscleGroup("Chest");
        s.setStartedAt(at); s.setEndedAt(at.plusSeconds(120)); s.setDurationSeconds(120);
        var set = new WorkoutSet(); set.setSession(s); set.setSetNumber(1); set.setReps(8); set.setWeightLbs(weight);
        s.getSets().add(set); sessions.save(s);
    }
}
