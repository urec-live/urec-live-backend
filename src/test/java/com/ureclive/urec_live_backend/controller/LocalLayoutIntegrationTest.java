package com.ureclive.urec_live_backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.FloorPlanRepository;
import com.ureclive.urec_live_backend.repository.GymRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "X-Map-Layout: local" reads and writes machine positions in a JSON file, never the database. */
class LocalLayoutIntegrationTest extends ApiIntegrationTestSupport {
    @Autowired FloorPlanRepository floors;
    @Autowired GymRepository gyms;
    @Value("${urec.map.local-layout-file}") String layoutFile;
    private final List<Long> createdFloors = new ArrayList<>();

    @BeforeEach @AfterEach void reset() throws Exception {
        assertTrue(layoutFile.startsWith("target/"), "never delete the repo's real layout file");
        Files.deleteIfExists(Path.of(layoutFile));
        createdFloors.forEach(floors::deleteById);
        createdFloors.clear();
    }

    FloorPlan floor(int level, boolean illustrative) {
        var f = new FloorPlan();
        f.setName("Local level " + level);
        f.setFloorNumber(level);
        f.setIllustrative(illustrative);
        f.setGymId(gyms.findByName("UREC").orElseThrow().getId());
        f = floors.save(f);
        createdFloors.add(f.getId());
        return f;
    }

    MockHttpServletRequestBuilder local(MockHttpServletRequestBuilder request) {
        return request.header("X-Map-Layout", "local");
    }

    JsonNode read(String token, MockHttpServletRequestBuilder request) throws Exception {
        String body = mvc.perform(request.header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    static JsonNode byCode(JsonNode machines, String code) {
        return StreamSupport.stream(machines.spliterator(), false)
                .filter(m -> code.equals(m.get("code").asText())).findFirst().orElse(null);
    }

    @Test void localSavesGoToTheFileAndOnlyLocalReadsSeeThem() throws Exception {
        var admin = tokenFor("local-layout-admin", "ROLE_ADMIN");
        var member = tokenFor("local-layout-member", "ROLE_USER");
        var f = floor(41, false);
        var bike = machine("LOCAL-LAYOUT-1", "Local bike", false);

        mvc.perform(local(json(put("/api/admin/floor-plans/" + f.getId() + "/equipment"),
                        List.of(fields("equipmentId", bike.getId(), "floorX", 120, "floorY", 80))))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());

        assertNull(equipmentRepository.findById(bike.getId()).orElseThrow().getFloorPlan(), "database untouched");
        JsonNode saved = objectMapper.readTree(Path.of(layoutFile).toFile());
        assertEquals(20, saved.get("pxPerMetre").asInt());
        assertEquals("LOCAL-LAYOUT-1", saved.get("machines").get(0).get("code").asText());
        assertEquals(41, saved.get("machines").get(0).get("level").asInt());
        assertEquals(120, saved.get("machines").get(0).get("x").asDouble());

        JsonNode localBike = byCode(read(member, local(get("/api/machines"))), "LOCAL-LAYOUT-1");
        assertEquals(f.getId(), localBike.get("floorPlanId").asLong());
        assertEquals(80, localBike.get("floorY").asDouble());
        assertTrue(byCode(read(member, get("/api/machines")), "LOCAL-LAYOUT-1").get("floorPlanId").isNull());

        JsonNode plans = read(member, local(get("/api/machines/floor-plans")));
        JsonNode plan = StreamSupport.stream(plans.spliterator(), false)
                .filter(p -> p.get("id").asLong() == f.getId()).findFirst().orElseThrow();
        assertNotNull(byCode(plan.get("equipment"), "LOCAL-LAYOUT-1"));
        assertNull(byCode(read(admin, local(get("/api/admin/floor-plans/unassigned-equipment"))), "LOCAL-LAYOUT-1"));
        assertNotNull(byCode(read(admin, get("/api/admin/floor-plans/unassigned-equipment")), "LOCAL-LAYOUT-1"));

        mvc.perform(local(delete("/api/admin/floor-plans/" + f.getId() + "/equipment/" + bike.getId()))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        assertEquals(0, objectMapper.readTree(Path.of(layoutFile).toFile()).get("machines").size());
        assertNotNull(byCode(read(admin, local(get("/api/admin/floor-plans/unassigned-equipment"))), "LOCAL-LAYOUT-1"));
    }

    @Test void cloudSavesLeaveTheFileAloneAndLocalSavesNeedARealFloor() throws Exception {
        var admin = tokenFor("local-layout-admin-2", "ROLE_ADMIN");
        var real = floor(42, false);
        var drawing = floor(43, true);
        var rower = machine("LOCAL-LAYOUT-2", "Local rower", false);

        mvc.perform(json(put("/api/admin/floor-plans/" + real.getId() + "/equipment"),
                        List.of(fields("equipmentId", rower.getId(), "floorX", 10, "floorY", 20)))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        assertEquals(real.getId(), equipmentRepository.findById(rower.getId()).orElseThrow().getFloorPlan().getId());
        assertFalse(Files.exists(Path.of(layoutFile)));

        mvc.perform(local(json(put("/api/admin/floor-plans/" + drawing.getId() + "/equipment"),
                        List.of(fields("equipmentId", rower.getId(), "floorX", 10, "floorY", 20))))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isBadRequest());
        mvc.perform(local(delete("/api/admin/floor-plans/" + real.getId() + "/equipment/" + rower.getId()))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isBadRequest()); // on the floor in the database, not in the file
        assertFalse(Files.exists(Path.of(layoutFile)));

        var cleanup = equipmentRepository.findById(rower.getId()).orElseThrow();
        cleanup.setFloorPlan(null);
        cleanup.setFloorX(null);
        cleanup.setFloorY(null);
        equipmentRepository.save(cleanup);
    }
}
