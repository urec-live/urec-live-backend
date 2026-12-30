package com.ureclive.urec_live_backend.controller;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;

class ExerciseCategoriesIntegrationTest extends ApiIntegrationTestSupport {

    @Test
    void stretchingIsItsOwnCategoryWithCommonStretches() throws Exception {
        String token = tokenFor("stretch-browser", "ROLE_USER");
        mvc.perform(
                        get("/api/exercises?trainingType=STRETCHING&size=200")
                                .header("Authorization", bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(greaterThanOrEqualTo(13)))
                .andExpect(jsonPath("$.content[*].trainingType", everyItem(is("STRETCHING"))))
                .andExpect(jsonPath("$.content[*].loggingMode", everyItem(is("DURATION"))))
                .andExpect(
                        jsonPath(
                                "$.content[*].name",
                                hasItems(
                                        "Butterfly Stretch",
                                        "Pigeon Stretch",
                                        "Cobra Stretch",
                                        "Overhead Triceps Stretch")));
        // Mobility keeps its own exercises
        mvc.perform(
                        get("/api/exercises?trainingType=MOBILITY&size=200")
                                .header("Authorization", bearer(token)))
                .andExpect(jsonPath("$.totalElements").value(10))
                .andExpect(jsonPath("$.content[*].name", hasItems("Cat Cow", "Calf Stretch")));
    }

    @Test
    void atMyGymKeepsEveryMobilityAndStretchingExercise() throws Exception {
        String token = tokenFor("mobility-at-urec", "ROLE_USER");
        for (String type : new String[] {"MOBILITY", "STRETCHING"}) {
            String all =
                    mvc.perform(
                                    get("/api/exercises?size=200&trainingType=" + type)
                                            .header("Authorization", bearer(token)))
                            .andReturn()
                            .getResponse()
                            .getContentAsString();
            int total = objectMapper.readTree(all).get("totalElements").asInt();
            mvc.perform(
                            get("/api/exercises?size=200&atMyGym=true&trainingType=" + type)
                                    .header("Authorization", bearer(token)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(total));
        }
        // A strength exercise still needs a machine at the gym; an equipment-free one doesn't
        custom(token, "Hallway Wall Hold", "STRENGTH");
        custom(token, "Hallway Hip Circles", "MOBILITY");
        mvc.perform(
                        get("/api/exercises?atMyGym=true&search=Hallway")
                                .header("Authorization", bearer(token)))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Hallway Hip Circles"));
        mvc.perform(get("/api/exercises?search=Hallway").header("Authorization", bearer(token)))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    private void custom(String token, String name, String trainingType) throws Exception {
        mvc.perform(
                        json(
                                        post("/api/exercises"),
                                        fields(
                                                "name",
                                                name,
                                                "muscleGroup",
                                                "Glutes",
                                                "equipmentType",
                                                "BODYWEIGHT",
                                                "trainingType",
                                                trainingType,
                                                "loggingMode",
                                                "DURATION",
                                                "instructions",
                                                "Ease in slowly."))
                                .header("Authorization", bearer(token)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trainingType").value(trainingType));
    }

    @Test
    void membersCanCreateTheirOwnStretches() throws Exception {
        custom(tokenFor("stretch-maker", "ROLE_USER"), "My Hip Opener", "STRETCHING");
    }
}
