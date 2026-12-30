package com.ureclive.urec_live_backend.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ureclive.urec_live_backend.entity.*;
import com.ureclive.urec_live_backend.repository.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ExerciseCatalogMetadataIntegrationTest extends ApiIntegrationTestSupport {
    @Autowired ExerciseRepository exercises;
    @Autowired GymExerciseCatalogRepository catalog;
    @Autowired GymRepository gyms;
    @Autowired UserRepository users;

    private Exercise fixture(String name) throws Exception {
        var exercise = exercises.save(new Exercise(name, "Back", null));
        var details =
                objectMapper.readTree(
                        getClass().getResourceAsStream("/catalog/lat-pulldown-metadata.json"));
        catalog.save(
                new GymExerciseCatalog(
                        gyms.findByName("UREC").orElseThrow().getId(),
                        exercise.getId(),
                        name,
                        "Catalog " + name,
                        details));
        return exercise;
    }

    @Test
    void publicDetailAndAliasSearchReturnPersistedGuidanceWithNumericIds() throws Exception {
        var e = fixture("Metadata pulldown");
        mvc.perform(get("/api/exercises/" + e.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(e.getId()))
                .andExpect(jsonPath("$.name").value("Metadata pulldown"))
                .andExpect(jsonPath("$.catalog.formCues.concentric[0]").isString())
                .andExpect(jsonPath("$.catalog.tempo.startingPosition").value(1))
                .andExpect(jsonPath("$.catalog.tempo.eccentric").value(4))
                .andExpect(jsonPath("$.catalog.muscleDefinitions.lat.description").isString())
                .andExpect(jsonPath("$.catalog.muscleDefinitions.lat.useCase").isString());
        mvc.perform(get("/api/exercises").param("search", "Lat Pull Down"))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.content[?(@.id == " + e.getId() + ")].catalog.tempo.concentric")
                                .value(org.hamcrest.Matchers.hasItem(2)));
    }

    @Test
    void connectedGymMetadataIsScopedAndPrivateExercisesRemainPrivate() throws Exception {
        var e = fixture("Scoped metadata pulldown");
        String token = tokenFor("metadata-other-gym", "ROLE_USER");
        var other = new Gym();
        other.setName("Metadata other gym");
        other = gyms.save(other);
        var user = users.findByUsername("metadata-other-gym").orElseThrow();
        user.setConnectedGymId(other.getId());
        users.save(user);
        getAs(token, "/api/exercises/" + e.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog.formCues.concentric[0]").isString())
                .andExpect(jsonPath("$.catalog.equipment").isEmpty())
                .andExpect(jsonPath("$.name").value("Scoped metadata pulldown"));
        e.setOwnerId(user.getId());
        exercises.save(e);
        mvc.perform(get("/api/exercises/" + e.getId())).andExpect(status().isNotFound());
        getAs(token, "/api/exercises/" + e.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog").isEmpty());
    }

    @Test
    void absentAndEmptyMetadataPreserveLegacyAndEmptyFields() throws Exception {
        var plain = exercises.save(new Exercise("Metadata plain exercise", "Chest", null));
        mvc.perform(get("/api/exercises/" + plain.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog").isEmpty());
        var empty = exercises.save(new Exercise("Metadata empty cues", "Core", null));
        var details =
                objectMapper.readTree(
                        "{\"aliases\":[],\"formCues\":{\"setup\":[]},\"tempo\":{},\"muscles\":{},\"muscleDefinitions\":{}}");
        catalog.save(
                new GymExerciseCatalog(
                        gyms.findByName("UREC").orElseThrow().getId(),
                        empty.getId(),
                        "empty-cues",
                        empty.getName(),
                        details));
        mvc.perform(get("/api/exercises/" + empty.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog.formCues.setup").isEmpty())
                .andExpect(jsonPath("$.catalog.tempo").isEmpty());
    }

    @Test
    void equipmentLinksRequireUrecConnectionButDefinitionsDoNot() throws Exception {
        var e = fixture("Equipment visibility metadata");
        mvc.perform(get("/api/exercises/" + e.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog.tempo.concentric").value(2))
                .andExpect(jsonPath("$.catalog.equipment").isEmpty());
        String token = tokenFor("metadata-connection", "ROLE_USER");
        getAs(token, "/api/exercises/" + e.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog.equipment[0].equipmentKey").isString());
        var user = users.findByUsername("metadata-connection").orElseThrow();
        user.setConnectedGymId(null);
        users.save(user);
        getAs(token, "/api/exercises/" + e.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog.equipment").isEmpty())
                .andExpect(jsonPath("$.catalog.tempo.concentric").value(2));
        mvc.perform(get("/api/exercises").header("Authorization", bearer(token))
                        .param("search", "Equipment visibility metadata"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].catalog.equipment").isEmpty());
    }
}
