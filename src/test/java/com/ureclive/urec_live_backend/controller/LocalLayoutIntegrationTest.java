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

/** "X-Map-Layout: local" reads and writes numbered copies of machines in a JSON file, never the database. */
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

    static JsonNode byField(JsonNode machines, String field, String value) {
        return StreamSupport.stream(machines.spliterator(), false)
                .filter(m -> value.equals(m.get(field).asText())).findFirst().orElse(null);
    }

    static JsonNode plan(JsonNode plans, long id) {
        return StreamSupport.stream(plans.spliterator(), false)
                .filter(p -> p.get("id").asLong() == id).findFirst().orElseThrow();
    }

    void saveLocal(String admin, FloorPlan f, Object body, int status) throws Exception {
        mvc.perform(local(json(put("/api/admin/floor-plans/" + f.getId() + "/equipment"), body))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().is(status));
    }

    @Test void localCopiesGoToTheFileAndOnlyLocalReadsSeeThem() throws Exception {
        var admin = tokenFor("local-layout-admin", "ROLE_ADMIN");
        var member = tokenFor("local-layout-member", "ROLE_USER");
        var f = floor(41, false);
        var bike = machine("LOCAL-LAYOUT-1", "Local bike", false);

        saveLocal(admin, f, List.of(
                fields("equipmentId", bike.getId(), "copy", 1, "floorX", 120, "floorY", 80),
                fields("equipmentId", bike.getId(), "copy", 2, "floorX", 200, "floorY", 90)), 200);

        assertNull(equipmentRepository.findById(bike.getId()).orElseThrow().getFloorPlan(), "database untouched");
        JsonNode saved = objectMapper.readTree(Path.of(layoutFile).toFile());
        assertEquals(20, saved.get("pxPerMetre").asInt());
        assertEquals(2, saved.get("machines").size());
        JsonNode firstSpot = saved.get("machines").get(0);
        assertEquals("LOCAL-LAYOUT-1", firstSpot.get("code").asText());
        assertEquals(1, firstSpot.get("copy").asInt());
        assertEquals(41, firstSpot.get("level").asInt());
        assertEquals(120, firstSpot.get("x").asDouble());

        // The app's map: one marker per copy, neutral, pointing back at the machine
        JsonNode copies = plan(read(member, local(get("/api/machines/floor-plans"))), f.getId()).get("equipment");
        assertEquals(2, copies.size());
        JsonNode second = byField(copies, "name", "Local bike #2");
        assertEquals(-(bike.getId() * 1000 + 2), second.get("id").asLong());
        assertEquals(bike.getId(), second.get("typeId").asLong());
        assertEquals(2, second.get("copy").asInt());
        assertEquals("No live status", second.get("status").asText());
        assertEquals(f.getId(), second.get("floorPlanId").asLong());
        assertEquals(90, second.get("floorY").asDouble());
        assertTrue(plan(read(member, get("/api/machines/floor-plans")), f.getId()).get("equipment").isEmpty());

        // The machine list stays the real machines, whatever the header
        JsonNode listed = byField(read(member, local(get("/api/machines"))), "code", "LOCAL-LAYOUT-1");
        assertEquals(bike.getId(), listed.get("id").asLong());
        assertTrue(listed.get("floorPlanId").isNull());
        assertTrue(listed.get("typeId").isNull());

        // The admin's floor shows the copies, and the catalog still offers the machine
        assertEquals(2, plan(read(admin, local(get("/api/admin/floor-plans"))), f.getId()).get("equipment").size());
        assertNotNull(byField(read(admin, local(get("/api/admin/floor-plans/unassigned-equipment"))), "code", "LOCAL-LAYOUT-1"));

        // Saving the floor's list replaces it, so removing every copy is an empty save
        saveLocal(admin, f, List.of(fields("equipmentId", bike.getId(), "copy", 2, "floorX", 50, "floorY", 60)), 200);
        assertEquals(List.of("Local bike #2"), names(plan(read(admin, local(get("/api/admin/floor-plans"))), f.getId()).get("equipment")));
        saveLocal(admin, f, List.of(), 200);
        assertEquals(0, objectMapper.readTree(Path.of(layoutFile).toFile()).get("machines").size());
    }

    static List<String> names(JsonNode machines) {
        return StreamSupport.stream(machines.spliterator(), false).map(m -> m.get("name").asText()).toList();
    }

    @Test void cloudSavesLeaveTheFileAloneAndLocalSavesNeedCopyNumbersAndARealFloor() throws Exception {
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

        saveLocal(admin, drawing, List.of(fields("equipmentId", rower.getId(), "copy", 1, "floorX", 10, "floorY", 20)), 400);
        saveLocal(admin, real, List.of(fields("equipmentId", rower.getId(), "floorX", 10, "floorY", 20)), 400);
        saveLocal(admin, real, List.of(fields("equipmentId", rower.getId(), "copy", 0, "floorX", 10, "floorY", 20)), 400);
        saveLocal(admin, real, List.of(fields("equipmentId", rower.getId(), "copy", 1000, "floorX", 10, "floorY", 20)), 400);
        saveLocal(admin, real, List.of(
                fields("equipmentId", rower.getId(), "copy", 1, "floorX", 10, "floorY", 20),
                fields("equipmentId", rower.getId(), "copy", 1, "floorX", 30, "floorY", 40)), 400);
        mvc.perform(local(delete("/api/admin/floor-plans/" + real.getId() + "/equipment/" + rower.getId()))
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isBadRequest()); // local removals are saves; never the database row
        assertFalse(Files.exists(Path.of(layoutFile)));
        assertEquals(real.getId(), equipmentRepository.findById(rower.getId()).orElseThrow().getFloorPlan().getId());

        var cleanup = equipmentRepository.findById(rower.getId()).orElseThrow();
        cleanup.setFloorPlan(null);
        cleanup.setFloorX(null);
        cleanup.setFloorY(null);
        equipmentRepository.save(cleanup);
    }
}
