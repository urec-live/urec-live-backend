package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Transactional
class PhotoImportIntegrationTest extends ApiIntegrationTestSupport {
    @Autowired FloorPlanRepository floors;
    @Autowired GymRepository gyms;
    @Autowired EquipmentPlacementRepository placements;

    @Test void previewIsPrivateAndPublishRejectsIncompleteOrStaleDrafts() throws Exception {
        var admin = bearer(tokenFor("review-admin","ROLE_ADMIN"));
        var member = bearer(tokenFor("review-member","ROLE_USER"));
        var floor = new FloorPlan();
        floor.setGymId(gyms.findByName("UREC").orElseThrow().getId());
        floor.setFloorNumber(2);
        floor.setName("Review");
        floors.save(floor);
        String path="/api/admin/floor-plans/"+floor.getId();
        mvc.perform(get(path+"/import-context").header("Authorization",member)).andExpect(status().isForbidden());
        var context = mvc.perform(get(path+"/import-context").header("Authorization",admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var revision=objectMapper.readTree(context).get("revision").asText();
        var movement=fields("name","Review Row","muscleGroup","Back","secondaryMuscles","Biceps",
                "equipmentType","MACHINE","trainingType","STRENGTH","loggingMode","WEIGHT_REPS");
        var type=fields("key","survey","name","Review station","category","Smart strength","manufacturer","EGYM",
                "exercises",List.of(movement));
        var pin=fields("typeKey","survey","copy",1,"floorX",120,"floorY",155,"floorSize",34,
                "assetTag","REVIEW-4","confirmed",false);
        var draft=fields("revision",revision,"types",List.of(type),"pins",List.of(pin),"removed",List.of());
        mvc.perform(json(post(path+"/publish-import"),draft).header("Authorization",admin)).andExpect(status().isBadRequest());
        pin.put("confirmed",true);
        mvc.perform(json(post(path+"/validate-import"),draft).header("Authorization",admin)).andExpect(status().isOk());
        assertTrue(placements.findAllByFloorPlanIdIn(List.of(floor.getId())).isEmpty());
        mvc.perform(json(post(path+"/publish-import"),draft).header("Authorization",admin)).andExpect(status().isOk());
        var saved=placements.findAllByFloorPlanIdIn(List.of(floor.getId()));
        assertEquals(1,saved.size());
        assertEquals("REVIEW-4",saved.getFirst().getAssetTag());
        mvc.perform(get("/api/machines/floor-plans").header("Authorization",member))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].equipment[?(@.name == 'Review station #1')].category")
                    .value(org.hamcrest.Matchers.hasItem("Smart strength")));
        mvc.perform(json(post(path+"/publish-import"),draft).header("Authorization",admin)).andExpect(status().isConflict());
    }
}
