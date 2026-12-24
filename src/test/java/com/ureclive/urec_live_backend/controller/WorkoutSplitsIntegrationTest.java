package com.ureclive.urec_live_backend.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.entity.PlanSwitch;
import com.ureclive.urec_live_backend.entity.WorkoutPlan;
import com.ureclive.urec_live_backend.repository.PlanSwitchRepository;
import com.ureclive.urec_live_backend.repository.UserRepository;
import com.ureclive.urec_live_backend.repository.WorkoutPlanRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Workout Splits page's API: listing a member's splits, switching the current one, deleting,
 * the 10-split limit, numbered duplicate names, and the switch history the app's week reads.
 * Each test signs in as its own member, since test data outlives the test.
 */
class WorkoutSplitsIntegrationTest extends ApiIntegrationTestSupport {
    private static final String PLANS = "/api/plans";
    private static final String SPLITS = PLANS + "/splits";

    @Autowired private WorkoutPlanRepository plans;
    @Autowired private PlanSwitchRepository switches;
    @Autowired private UserRepository users;

    @Test
    void listsSplitsOldestFirstWithoutPlansFromBeforeThePage() throws Exception {
        String token = tokenFor("splits-list", "ROLE_USER");
        // What an older app left behind: a plan it switched off, never shown on the page
        hiddenPlan("splits-list", "Old plan");

        long first = create(token, "First", true);
        JsonNode list = splits(token);
        assertEquals(10, list.get("limit").asInt());
        assertEquals(List.of(first), ids(list));
        assertTrue(list.get("splits").get(0).get("active").asBoolean());

        // The default POST (what older apps send) makes the new plan current and keeps the old one listed
        long second = create(token, "Second", true);
        list = splits(token);
        assertEquals(List.of(first, second), ids(list));
        assertFalse(list.get("splits").get(0).get("active").asBoolean());
        assertTrue(list.get("splits").get(1).get("active").asBoolean());
        assertSwitch(list, 0, null, first);
        assertSwitch(list, 1, first, second);
        assertEquals(2, list.get("switches").size());
    }

    @Test
    void finalizeWithoutMakeCurrentKeepsTheCurrentSplitUnlessThereIsNone() throws Exception {
        String token = tokenFor("splits-finalize", "ROLE_USER");

        // The first split becomes current anyway, so the week isn't left without one
        long first = create(token, "First", false);
        getAs(token, PLANS + "/me").andExpect(jsonPath("$.id").value(first));

        long second = create(token, "Second", false);
        getAs(token, PLANS + "/me").andExpect(jsonPath("$.id").value(first));
        JsonNode list = splits(token);
        assertEquals(List.of(first, second), ids(list));
        assertFalse(list.get("splits").get(1).get("active").asBoolean());
        assertEquals(1, list.get("switches").size());
        assertSwitch(list, 0, null, first);
    }

    @Test
    void activateSwitchesTheCurrentSplitAndRecordsWhen() throws Exception {
        String token = tokenFor("splits-activate", "ROLE_USER");
        long first = create(token, "Push Pull Legs", true);
        long second = create(token, "Upper Lower", false);

        Instant before = Instant.now();
        activate(token, second).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(second))
                .andExpect(jsonPath("$.active").value(true));
        Instant after = Instant.now();
        getAs(token, PLANS + "/me").andExpect(jsonPath("$.id").value(second));

        JsonNode list = splits(token);
        assertFalse(list.get("splits").get(0).get("active").asBoolean());
        assertTrue(list.get("splits").get(1).get("active").asBoolean());
        assertEquals(2, list.get("switches").size());
        assertSwitch(list, 1, first, second);
        Instant at = Instant.parse(list.get("switches").get(1).get("at").asText());
        assertFalse(at.isBefore(before.minusMillis(1)));
        assertFalse(at.isAfter(after.plusMillis(1)));

        // Tapping the current split again changes nothing
        activate(token, second).andExpect(status().isOk());
        assertEquals(2, splits(token).get("switches").size());
    }

    @Test
    void deletingTheCurrentSplitLeavesNoneUntilOneIsPicked() throws Exception {
        String token = tokenFor("splits-delete", "ROLE_USER");
        long first = create(token, "Current", true);
        long second = create(token, "Saved", false);

        deletePlan(token, first).andExpect(status().isNoContent());
        getAs(token, PLANS + "/me").andExpect(status().isNoContent());
        JsonNode list = splits(token);
        assertEquals(List.of(second), ids(list));
        assertFalse(list.get("splits").get(0).get("active").asBoolean());
        assertEquals(2, list.get("switches").size());
        assertSwitch(list, 1, first, null);

        // Deleted already (on another phone): 404, which the app counts as done
        deletePlan(token, first).andExpect(status().isNotFound());
        activate(token, first).andExpect(status().isNotFound());

        // Deleting a split that isn't current isn't a switch
        long third = create(token, "Third", false);
        assertEquals(3, splits(token).get("switches").size());
        getAs(token, PLANS + "/me").andExpect(jsonPath("$.id").value(third));
        deletePlan(token, second).andExpect(status().isNoContent());
        assertEquals(3, splits(token).get("switches").size());
    }

    @Test
    void refusesAnEleventhSplitHoweverItIsAdded() throws Exception {
        String token = tokenFor("splits-limit", "ROLE_USER");
        // Hidden plans from before the page don't count
        hiddenPlan("splits-limit", "Old plan");
        List<Long> ids = new ArrayList<>();
        for (int i = 1; i <= 10; i++) ids.add(create(token, "Split " + i, i % 2 == 0));
        // Every second one was made current, so the last one is
        long currentId = ids.get(9);
        getAs(token, PLANS + "/me").andExpect(jsonPath("$.id").value(currentId));

        expectLimit(mvc.perform(json(post(PLANS), plan("Eleventh")).header(HttpHeaders.AUTHORIZATION, bearer(token))));
        expectLimit(mvc.perform(json(post(PLANS).param("makeCurrent", "false"), plan("Eleventh"))
                .header(HttpHeaders.AUTHORIZATION, bearer(token))));
        expectLimit(mvc.perform(post(PLANS + "/" + ids.get(0) + "/copy").header(HttpHeaders.AUTHORIZATION, bearer(token))));
        // A guest's plan imported at sign-up, replacing the current split
        expectLimit(putJsonAs(token, PLANS + "/me/imports/" + UUID.randomUUID(),
                fields("plan", plan("Device routine"), "ownerUsername", "splits-limit", "replacePlanId", currentId)));
        assertEquals(10, splits(token).get("splits").size());
        getAs(token, PLANS + "/me").andExpect(jsonPath("$.id").value(currentId));

        // Deleting one makes room again
        deletePlan(token, ids.get(3)).andExpect(status().isNoContent());
        create(token, "Eleventh", false);
        expectLimit(mvc.perform(json(post(PLANS), plan("Twelfth")).header(HttpHeaders.AUTHORIZATION, bearer(token))));
    }

    @Test
    void numbersANameAnotherSplitHas() throws Exception {
        String token = tokenFor("splits-names", "ROLE_USER");
        hiddenPlan("splits-names", "Legacy");

        assertEquals("Push Pull Legs", name(token, create(token, "Push Pull Legs", true)));
        long lowerCase = create(token, " push pull legs ", false);
        assertEquals("push pull legs 2", name(token, lowerCase));
        assertEquals("Push Pull Legs 3", name(token, create(token, "Push Pull Legs", false)));
        // A freed number is used again
        deletePlan(token, lowerCase).andExpect(status().isNoContent());
        assertEquals("Push Pull Legs 2", name(token, create(token, "Push Pull Legs", false)));
        // Hidden plans' names are free
        assertEquals("Legacy", name(token, create(token, "Legacy", false)));

        // Copies too
        long upper = create(token, "Upper", false);
        long copy = copy(token, upper);
        assertEquals("Upper (copy)", name(token, copy));
        assertEquals("Upper (copy) 2", name(token, copy(token, upper)));

        // A long name is shortened so the number fits in 100 characters
        String longName = "L".repeat(100);
        long longPlan = create(token, longName, false);
        String numbered = name(token, create(token, longName, false));
        assertEquals("L".repeat(98) + " 2", numbered);
        assertEquals("L".repeat(93) + " (copy)", name(token, copy(token, longPlan)));

        // Renaming keeps the name as typed
        mvc.perform(json(put(PLANS + "/" + copy), plan("Upper")).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Upper"));
    }

    @Test
    void anotherMembersOrAHiddenPlanIsNotFound() throws Exception {
        String token = tokenFor("splits-owner", "ROLE_USER");
        String otherToken = tokenFor("splits-stranger", "ROLE_USER");
        long theirs = create(otherToken, "Theirs", true);
        long hidden = hiddenPlan("splits-owner", "Old plan");

        activate(token, theirs).andExpect(status().isNotFound());
        deletePlan(token, theirs).andExpect(status().isNotFound());
        mvc.perform(json(put(PLANS + "/" + theirs), plan("Mine now")).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
        activate(token, hidden).andExpect(status().isNotFound());
        getAs(otherToken, PLANS + "/me").andExpect(jsonPath("$.id").value(theirs))
                .andExpect(jsonPath("$.name").value("Theirs"));
        assertTrue(ids(splits(token)).isEmpty());
    }

    @Test
    void switchHistoryGoesBackAsFarAsAskedUpTo31Days() throws Exception {
        String token = tokenFor("splits-history", "ROLE_USER");
        long userId = users.findByUsername("splits-history").orElseThrow().getId();
        Instant now = Instant.now();
        switches.save(new PlanSwitch(userId, 1L, 2L, now.minus(Duration.ofDays(40))));
        switches.save(new PlanSwitch(userId, 2L, 3L, now.minus(Duration.ofDays(10))));
        switches.save(new PlanSwitch(userId, 3L, 4L, now.minus(Duration.ofDays(2))));

        // Without since: the last 8 days
        JsonNode list = splits(token);
        assertEquals(1, list.get("switches").size());
        assertSwitch(list, 0, 3L, 4L);

        list = splits(token, now.minus(Duration.ofDays(12)));
        assertEquals(2, list.get("switches").size());
        assertSwitch(list, 0, 2L, 3L);

        // At most 31 days back
        assertEquals(2, splits(token, now.minus(Duration.ofDays(60))).get("switches").size());
    }

    private long create(String token, String name, boolean makeCurrent) throws Exception {
        String body = mvc.perform(json(post(PLANS).param("makeCurrent", String.valueOf(makeCurrent)), plan(name))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    private long copy(String token, long planId) throws Exception {
        String body = mvc.perform(post(PLANS + "/" + planId + "/copy").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(false))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    private ResultActions activate(String token, long planId) throws Exception {
        return mvc.perform(post(PLANS + "/" + planId + "/activate").header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions deletePlan(String token, long planId) throws Exception {
        return mvc.perform(delete(PLANS + "/" + planId).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private JsonNode splits(String token) throws Exception {
        return objectMapper.readTree(getAs(token, SPLITS).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private JsonNode splits(String token, Instant since) throws Exception {
        return objectMapper.readTree(getAs(token, SPLITS + "?since=" + since.toEpochMilli())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private String name(String token, long planId) throws Exception {
        for (JsonNode split : splits(token).get("splits")) {
            if (split.get("id").asLong() == planId) return split.get("name").asText();
        }
        throw new AssertionError("Split " + planId + " isn't listed");
    }

    private static List<Long> ids(JsonNode list) {
        List<Long> ids = new ArrayList<>();
        list.get("splits").forEach(split -> ids.add(split.get("id").asLong()));
        return ids;
    }

    private static void assertSwitch(JsonNode list, int index, Long from, Long to) {
        JsonNode change = list.get("switches").get(index);
        assertEquals(from, change.get("fromPlanId").isNull() ? null : change.get("fromPlanId").asLong());
        assertEquals(to, change.get("toPlanId").isNull() ? null : change.get("toPlanId").asLong());
    }

    private static void expectLimit(ResultActions result) throws Exception {
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SPLIT_LIMIT"))
                .andExpect(jsonPath("$.limit").value(10));
    }

    private static java.util.Map<String, Object> plan(String name) {
        return fields("name", name, "days", List.of(fields("dayOfWeek", 1, "label", "Push",
                "items", List.of(fields("muscleGroup", "Chest", "targetCount", 1)))));
    }

    /** A plan an older app switched off: not current and not listed. */
    private long hiddenPlan(String username, String name) {
        WorkoutPlan plan = new WorkoutPlan();
        plan.setUser(users.findByUsername(username).orElseThrow());
        plan.setName(name);
        plan.setActive(false);
        return plans.save(plan).getId();
    }
}
