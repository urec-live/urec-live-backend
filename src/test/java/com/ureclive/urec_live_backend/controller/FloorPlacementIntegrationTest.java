package com.ureclive.urec_live_backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.EquipmentPlacement;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.entity.Gym;
import com.ureclive.urec_live_backend.repository.EquipmentPlacementRepository;
import com.ureclive.urec_live_backend.repository.FloorPlanRepository;
import com.ureclive.urec_live_backend.repository.GymRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The Floor Map saves numbered copies of machines (equipment_placements); both maps list them. */
class FloorPlacementIntegrationTest extends ApiIntegrationTestSupport {
    @Autowired FloorPlanRepository floors;
    @Autowired GymRepository gyms;
    @Autowired EquipmentPlacementRepository placements;
    private final List<Long> createdFloors = new ArrayList<>();

    @AfterEach void reset() {
        placements.deleteAll(placements.findAllByFloorPlanIdIn(createdFloors));
        createdFloors.forEach(floors::deleteById);
        createdFloors.clear();
    }

    FloorPlan floor(String name) {
        var f = new FloorPlan();
        f.setName(name);
        f.setFloorNumber(40 + createdFloors.size());
        f.setGymId(gyms.findByName("UREC").orElseThrow().getId());
        f = floors.save(f);
        createdFloors.add(f.getId());
        return f;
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

    static List<String> names(JsonNode machines) {
        return StreamSupport.stream(machines.spliterator(), false).map(m -> m.get("name").asText()).toList();
    }

    static Object copy(Equipment type, int copy, double x, double y) {
        return fields("equipmentId", type.getId(), "copy", copy, "floorX", x, "floorY", y);
    }

    ResultActions save(String admin, FloorPlan f, Object body, int status) throws Exception {
        return mvc.perform(json(put("/api/admin/floor-plans/" + f.getId() + "/equipment"), body)
                        .header("Authorization", bearer(admin)))
                .andExpect(status().is(status));
    }

    List<String> saved(FloorPlan f) {
        return placements.findAllByFloorPlanIdIn(List.of(f.getId())).stream()
                .map(p -> p.getEquipmentId() + "#" + p.getCopyNumber() + "@" + p.getFloorX().intValue())
                .sorted().toList();
    }

    @Test void copiesSaveToTheDatabaseAndBothMapsListThem() throws Exception {
        var admin = tokenFor("placement-admin", "ROLE_ADMIN");
        var member = tokenFor("placement-member", "ROLE_USER");
        var f = floor("Placement level");
        var bike = machine("PLACEMENT-1", "Placement bike", false);
        var unmapped = machine("PLACEMENT-UNMAPPED", "Unmapped equipment", false);

        save(admin, f, List.of(copy(bike, 1, 120, 80), copy(bike, 2, 200, 90)), 200);
        assertEquals(List.of(bike.getId() + "#1@120", bike.getId() + "#2@200"), saved(f));
        assertNull(equipmentRepository.findById(bike.getId()).orElseThrow().getFloorPlan(), "the machine row is the type");

        // The app's map: one marker per copy, neutral, pointing back at the machine
        JsonNode floorPlans = read(member, get("/api/machines/floor-plans"));
        JsonNode unmappedItems = plan(floorPlans, 0L).get("equipment");
        JsonNode unmappedItem = byField(unmappedItems, "code", "PLACEMENT-UNMAPPED");
        assertEquals(unmapped.getId(), unmappedItem.get("id").asLong());
        assertTrue(unmappedItem.get("floorX").isNull());
        assertTrue(unmappedItem.get("floorY").isNull());
        assertNull(byField(unmappedItems, "code", "PLACEMENT-1"));
        JsonNode copies = plan(floorPlans, f.getId()).get("equipment");
        assertEquals(List.of("Placement bike #1", "Placement bike #2"), names(copies));
        JsonNode second = byField(copies, "name", "Placement bike #2");
        assertEquals(-(bike.getId() * 1000 + 2), second.get("id").asLong());
        assertEquals(bike.getId(), second.get("typeId").asLong());
        assertEquals(2, second.get("copy").asInt());
        assertEquals("No live status", second.get("status").asText());
        assertEquals(f.getId(), second.get("floorPlanId").asLong());
        assertEquals(90, second.get("floorY").asDouble());
        assertTrue(second.get("muscleGroups").isArray());

        // The machine list stays the real machines
        JsonNode listed = byField(read(member, get("/api/machines")), "code", "PLACEMENT-1");
        assertEquals(bike.getId(), listed.get("id").asLong());
        assertTrue(listed.get("typeId").isNull());

        // The admin's floor shows the copies, and the catalog still offers the machine
        assertEquals(2, plan(read(admin, get("/api/admin/floor-plans")), f.getId()).get("equipment").size());
        assertNotNull(byField(read(admin, get("/api/admin/floor-plans/unassigned-equipment")), "code", "PLACEMENT-1"));

        // Saving again with the same numbers (moved) works: the old rows go before the new ones go in
        save(admin, f, List.of(copy(bike, 1, 130, 80), copy(bike, 2, 210, 90)), 200);
        assertEquals(List.of(bike.getId() + "#1@130", bike.getId() + "#2@210"), saved(f));
        // The list is the floor's whole list: leaving #1 out removes it, and an empty list clears the floor
        save(admin, f, List.of(copy(bike, 2, 50, 60)), 200);
        assertEquals(List.of("Placement bike #2"), names(plan(read(admin, get("/api/admin/floor-plans")), f.getId()).get("equipment")));
        save(admin, f, List.of(), 200);
        assertEquals(List.of(), saved(f));
    }

    @Test void copiesKeepTheirMarkerSize() throws Exception {
        var admin = tokenFor("placement-admin-size", "ROLE_ADMIN");
        var member = tokenFor("placement-member-size", "ROLE_USER");
        var f = floor("Sized placement floor");
        var rack = machine("PLACEMENT-SIZE", "Placement rack", false);
        Object big = fields("equipmentId", rack.getId(), "copy", 1, "floorX", 100, "floorY", 100, "floorSize", 80);

        // A size outside 20 to 160 is refused, and nothing is saved
        save(admin, f, List.of(fields("equipmentId", rack.getId(), "copy", 1, "floorX", 100, "floorY", 100, "floorSize", 19)), 400);
        save(admin, f, List.of(fields("equipmentId", rack.getId(), "copy", 1, "floorX", 100, "floorY", 100, "floorSize", 161)), 400);
        assertEquals(List.of(), saved(f));

        // A size is kept per copy; a copy saved without one has none (the default)
        save(admin, f, List.of(big, copy(rack, 2, 200, 100),
                fields("equipmentId", rack.getId(), "copy", 3, "floorX", 300, "floorY", 100, "floorSize", 20),
                fields("equipmentId", rack.getId(), "copy", 4, "floorX", 400, "floorY", 100, "floorSize", 160)), 200);
        JsonNode adminCopies = plan(read(admin, get("/api/admin/floor-plans")), f.getId()).get("equipment");
        assertEquals(80, byField(adminCopies, "name", "Placement rack #1").get("floorSize").asInt());
        assertTrue(byField(adminCopies, "name", "Placement rack #2").get("floorSize").isNull());
        assertEquals(20, byField(adminCopies, "name", "Placement rack #3").get("floorSize").asInt());
        assertEquals(160, byField(adminCopies, "name", "Placement rack #4").get("floorSize").asInt());
        // The app's map gets it too
        JsonNode appCopies = plan(read(member, get("/api/machines/floor-plans")), f.getId()).get("equipment");
        assertEquals(80, byField(appCopies, "name", "Placement rack #1").get("floorSize").asInt());
    }

    @Test void savesAreCheckedAndAllOrNothing() throws Exception {
        var admin = tokenFor("placement-admin-2", "ROLE_ADMIN");
        var first = floor("First placement floor");
        var second = floor("Second placement floor");
        var rower = machine("PLACEMENT-2", "Placement rower", false);

        save(admin, first, List.of(fields("equipmentId", rower.getId(), "floorX", 10, "floorY", 20)), 400);
        save(admin, first, List.of(copy(rower, 0, 10, 20)), 400);
        save(admin, first, List.of(copy(rower, 1000, 10, 20)), 400);
        save(admin, first, List.of(copy(rower, 1, 10, 20), copy(rower, 1, 30, 40)), 400);
        save(admin, first, List.of(copy(rower, 1, -5, 20)), 400);
        assertEquals(List.of(), saved(first));

        save(admin, first, List.of(copy(rower, 1, 10, 20)), 200);
        // A number the machine already uses on another floor is refused, naming it, and nothing is saved
        String body = save(admin, second, List.of(copy(rower, 2, 10, 20), copy(rower, 1, 30, 40)), 409)
                .andReturn().getResponse().getContentAsString();
        assertEquals("Placement rower #1 is already on First placement floor", objectMapper.readTree(body).get("message").asText());
        assertEquals(List.of(), saved(second));
        // A bad entry fails the whole save, so the floor keeps what it had
        save(admin, first, List.of(copy(rower, 1, 50, 20), copy(rower, 3, 9999, 20)), 400);
        assertEquals(List.of(rower.getId() + "#1@10"), saved(first));
    }

    @Test void copiesOfDeletedMachinesHideAndFloorsKeepTheirCopiesInside() throws Exception {
        var admin = tokenFor("placement-admin-3", "ROLE_ADMIN");
        var f = floor("Third placement floor");
        var press = machine("PLACEMENT-3", "Placement press", false);
        var squat = machine("PLACEMENT-4", "Placement squat", false);
        save(admin, f, List.of(copy(press, 1, 200, 20), copy(squat, 1, 50, 20)), 200);

        machine("PLACEMENT-3", "Placement press", true);
        assertEquals(List.of("Placement squat #1"), names(plan(read(admin, get("/api/admin/floor-plans")), f.getId()).get("equipment")));
        machine("PLACEMENT-3", "Placement press", false);

        // Shrinking the floor can't strand a copy outside it
        mvc.perform(json(put("/api/admin/floor-plans/" + f.getId()), fields("width", 100)).header("Authorization", bearer(admin)))
                .andExpect(status().isBadRequest());
        mvc.perform(json(put("/api/admin/floor-plans/" + f.getId()), fields("width", 300)).header("Authorization", bearer(admin)))
                .andExpect(status().isOk());

        // Deleting the floor takes its copies with it, so their numbers are free again
        mvc.perform(delete("/api/admin/floor-plans/" + f.getId()).header("Authorization", bearer(admin)))
                .andExpect(status().isNoContent());
        assertEquals(List.of(), saved(f));
        assertTrue(placements.findAllByEquipmentIdIn(List.of(press.getId(), squat.getId())).isEmpty());
    }

    @Test void anotherGymsMachineIsRefused() throws Exception {
        var admin = tokenFor("placement-admin-4", "ROLE_ADMIN");
        var f = floor("Fourth placement floor");
        var other = gyms.findByName("Other map gym").orElseGet(() -> {
            var g = new Gym();
            g.setName("Other map gym");
            return gyms.save(g);
        });
        var theirs = machine("PLACEMENT-5", "Placement elsewhere", false);
        theirs.setGymId(other.getId());
        equipmentRepository.save(theirs);

        save(admin, f, List.of(copy(theirs, 1, 10, 20)), 404);
        assertEquals(List.of(), saved(f));
        assertEquals(List.<EquipmentPlacement>of(), placements.findAllByEquipmentIdIn(List.of(theirs.getId())));
    }
}
