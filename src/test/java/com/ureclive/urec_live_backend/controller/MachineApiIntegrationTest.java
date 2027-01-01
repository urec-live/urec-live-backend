package com.ureclive.urec_live_backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.EquipmentPlacement;
import com.ureclive.urec_live_backend.entity.EquipmentStatuses;
import com.ureclive.urec_live_backend.entity.Exercise;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.EquipmentPlacementRepository;
import com.ureclive.urec_live_backend.repository.ExerciseRepository;
import com.ureclive.urec_live_backend.repository.FloorPlanRepository;
import com.ureclive.urec_live_backend.repository.GymRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.support.AbstractSubscribableChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The machine endpoints behind the app's Equipment tab and workout screens, called as a member
 * connected to the UREC gym (they need sign-in and only show the member's gym). Boots the whole app
 * on in-memory H2 (the "test" profile, which also runs the DataInitializer's ~95 seeded machines,
 * all in UREC). Shares one cached Spring context with the other API tests.
 */
class MachineApiIntegrationTest extends ApiIntegrationTestSupport {

    // "MF-" codes never clash with the seeded BP001 and friends or the help request tests' "HR-" ones
    private static final String CABLE = "MF-CABLE";
    private static final List<String> CABLE_GROUPS = List.of("Chest", "Triceps");
    private static final List<String> CABLE_EXERCISES = List.of("MF Cable Fly", "MF Crossover", "MF Pushdown");

    @Autowired private ExerciseRepository exerciseRepository;
    @Autowired private GymRepository gymRepository;
    @Autowired private FloorPlanRepository floorPlanRepository;
    @Autowired private EquipmentPlacementRepository placementRepository;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired @Qualifier("brokerChannel") private AbstractSubscribableChannel brokerChannel;

    private long cableId;
    private String memberToken;

    @BeforeEach
    void cableStationWithAChestAndATricepsExercise() {
        memberToken = tokenFor("mf_member", "USER");
        cableId = transactionTemplate.execute(tx -> {
            Equipment cable = equipmentRepository.findByCode(CABLE)
                    .orElseGet(() -> new Equipment(CABLE, "MF Cable Station", EquipmentStatuses.AVAILABLE, null));
            cable.setStatus(EquipmentStatuses.AVAILABLE);
            cable.setGymId(gymRepository.findByName("UREC").orElseThrow().getId());
            link(cable, "MF Cable Fly", "Chest");
            link(cable, "MF Pushdown", "Triceps");
            link(cable, "MF Crossover", "Chest");
            return equipmentRepository.save(cable).getId();
        });
    }

    private void link(Equipment equipment, String exerciseName, String muscleGroup) {
        if (equipment.getExercises().stream().anyMatch(e -> e.getName().equals(exerciseName))) return;
        Exercise exercise = exerciseRepository.findByNameIgnoreCase(exerciseName)
                .orElseGet(() -> exerciseRepository.save(new Exercise(exerciseName, muscleGroup, null)));
        equipment.addExercise(exercise);
    }

    @Test
    void machineListIncludesEachMachinesExercisesAndMuscleGroups() throws Exception {
        JsonNode machines = getJson("/api/machines");

        JsonNode cable = byCode(machines, CABLE);
        assertEquals(CABLE_GROUPS, texts(cable.get("muscleGroups")));
        assertEquals(CABLE_EXERCISES, texts(cable.get("exerciseNames")));
        for (JsonNode machine : machines) {
            assertTrue(machine.get("muscleGroups").isArray(), "every machine has the field: " + machine);
            assertTrue(machine.get("exerciseNames").isArray(), "every machine has the field: " + machine);
        }
    }

    @Test
    void singleMachineAndMachinesForAnExerciseIncludeMuscleGroups() throws Exception {
        assertEquals(CABLE_GROUPS, texts(getJson("/api/machines/" + cableId).get("muscleGroups")));
        assertEquals(CABLE_GROUPS, texts(getJson("/api/machines/code/" + CABLE).get("muscleGroups")));

        // Listed under a non-primary exercise: "exercise" is the one asked for, the groups are all of them
        JsonNode forPushdown = byCode(getJson("/api/machines/exercise/{name}", "MF Pushdown"), CABLE);
        assertEquals("MF Pushdown", forPushdown.get("exercise").asText());
        assertEquals(CABLE_GROUPS, texts(forPushdown.get("muscleGroups")));
        assertEquals(CABLE_EXERCISES, texts(forPushdown.get("exerciseNames")));
    }

    @Test
    void floorPlanMachinesIncludeMuscleGroups() throws Exception {
        List<String> seen = new ArrayList<>();
        for (JsonNode floor : getJson("/api/machines/floor-plans")) {
            for (JsonNode machine : floor.get("equipment")) {
                assertTrue(machine.get("muscleGroups").isArray(), "every floor machine has the field: " + machine);
                seen.addAll(texts(machine.get("muscleGroups")));
            }
        }
        assertFalse(seen.isEmpty(), "the seeded machines are linked to exercises, so some groups show up");
    }

    @Test
    void statusChangeResponseAndBroadcastCarryMuscleGroups() throws Exception {
        List<JsonNode> responses = new ArrayList<>();
        List<JsonNode> broadcasts = machineBroadcastsDuring(() ->
                responses.add(objectMapper.readTree(mvc.perform(put("/api/machines/code/{code}/status", CABLE)
                                .header(HttpHeaders.AUTHORIZATION, bearer(memberToken))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"In Use\"}"))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString())));

        JsonNode response = responses.get(0);
        assertEquals("In Use", response.get("status").asText());
        assertEquals(CABLE_GROUPS, texts(response.get("muscleGroups")));

        // What the app's live updates receive, so a patched machine keeps its groups
        assertEquals(1, broadcasts.size());
        JsonNode broadcast = broadcasts.get(0);
        assertEquals(CABLE, broadcast.get("code").asText());
        assertEquals("In Use", broadcast.get("status").asText());
        assertEquals(CABLE_GROUPS, texts(broadcast.get("muscleGroups")));
        assertEquals(CABLE_EXERCISES, texts(broadcast.get("exerciseNames")));
    }

    /**
     * Staff changes (the out-of-order switch, the admin Equipment page, the automatic return to
     * service) broadcast through MachineStatusService, not MachineController. The app applies that
     * broadcast to every saved list, so it needs the same fields.
     */
    @Test
    void staffTakingAMachineOutOfOrderBroadcastsItsExercisesToo() throws Exception {
        String adminToken = tokenFor("mf_admin", "ADMIN");
        List<JsonNode> broadcasts = machineBroadcastsDuring(() ->
                putJsonAs(adminToken, ADMIN_API + "/equipment/" + cableId + "/out-of-order", Map.of("outOfOrder", true))
                        .andExpect(status().isOk()));

        assertEquals(1, broadcasts.size());
        JsonNode broadcast = broadcasts.get(0);
        assertEquals(CABLE, broadcast.get("code").asText());
        assertEquals(EquipmentStatuses.OUT_OF_ORDER, broadcast.get("status").asText());
        assertEquals(CABLE_GROUPS, texts(broadcast.get("muscleGroups")));
        assertEquals(CABLE_EXERCISES, texts(broadcast.get("exerciseNames")));
    }

    /**
     * Each machine's exercises are a lazy collection. Without batch fetching, listing N machines ran
     * 1 + N queries, which on Neon took ~1.7 s for the 95 seeded machines. The gym check must not
     * look the member up per machine either (it ran 2 per machine once, 197 queries).
     */
    @Test
    void machineListsUseAFixedNumberOfQueries() throws Exception {
        long machines = equipmentRepository.count();
        assertTrue(machines >= 50, "needs the seeded machines to mean anything, found " + machines);

        // A floor with a copy of every machine, so the floor plans list goes through the copies
        FloorPlan floor = new FloorPlan();
        floor.setName("Query count floor");
        floor.setFloorNumber(90);
        floor.setGymId(gymRepository.findByName("UREC").orElseThrow().getId());
        FloorPlan savedFloor = floorPlanRepository.save(floor);
        List<EquipmentPlacement> copies = placementRepository.saveAll(equipmentRepository.findAllByDeletedFalse().stream()
                .map(e -> new EquipmentPlacement(e.getId(), 900, savedFloor.getId(), 10, 10, null))
                .toList());

        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean wasEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            // A handful at most; an async activity-log write from another test may land in the window
            long listQueries = queriesFor(statistics, "/api/machines");
            assertTrue(listQueries < 10, "GET /api/machines ran " + listQueries + " queries for " + machines + " machines");

            long floorQueries = queriesFor(statistics, "/api/machines/floor-plans");
            assertTrue(floorQueries < 10, "GET /api/machines/floor-plans ran " + floorQueries + " queries for " + copies.size() + " copies");

            // The machine picker's list; Running has the 6 seeded treadmills
            long pickerQueries = queriesFor(statistics, "/api/machines/exercise/Running");
            assertTrue(pickerQueries < 8, "GET /api/machines/exercise/Running ran " + pickerQueries + " queries for 6 machines");

            // Their 3D demos are looked up together too: the cable station has 3 exercises, Chest more
            long exerciseQueries = queriesFor(statistics, "/api/machines/" + cableId + "/exercises");
            assertTrue(exerciseQueries < 8, "GET /api/machines/{id}/exercises ran " + exerciseQueries + " queries for 3 exercises");
            int chest = getJson("/api/machines/exercises/muscle/Chest").size();
            assertTrue(chest > 5, "needs the seeded chest exercises to mean anything, found " + chest);
            long groupQueries = queriesFor(statistics, "/api/machines/exercises/muscle/Chest");
            assertTrue(groupQueries < 6, "GET /api/machines/exercises/muscle/Chest ran " + groupQueries + " queries for " + chest + " exercises");
        } finally {
            statistics.setStatisticsEnabled(wasEnabled);
            placementRepository.deleteAll(copies);
            floorPlanRepository.delete(savedFloor);
        }
    }

    private interface Request {
        void run() throws Exception;
    }

    /** Runs the request and returns what it sent to /topic/machines, as the app's live updates get it. */
    private List<JsonNode> machineBroadcastsDuring(Request request) throws Exception {
        List<Message<?>> broadcasts = new CopyOnWriteArrayList<>();
        ChannelInterceptor capture = new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                if ("/topic/machines".equals(SimpMessageHeaderAccessor.getDestination(message.getHeaders()))) {
                    broadcasts.add(message);
                }
                return message;
            }
        };
        brokerChannel.addInterceptor(capture);
        try {
            request.run();
        } finally {
            brokerChannel.removeInterceptor(capture);
        }
        List<JsonNode> payloads = new ArrayList<>();
        for (Message<?> message : broadcasts) {
            payloads.add(objectMapper.readTree((byte[]) message.getPayload()));
        }
        return payloads;
    }

    private long queriesFor(Statistics statistics, String url) throws Exception {
        statistics.clear();
        getAs(memberToken, url).andExpect(status().isOk());
        return statistics.getPrepareStatementCount();
    }

    private JsonNode getJson(String urlTemplate, Object... uriVariables) throws Exception {
        String json = mvc.perform(get(urlTemplate, uriVariables).header(HttpHeaders.AUTHORIZATION, bearer(memberToken)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json);
    }

    private static JsonNode byCode(JsonNode machines, String code) {
        for (JsonNode machine : machines) {
            if (code.equals(machine.get("code").asText())) return machine;
        }
        return fail(code + " is missing from " + machines);
    }

    private static List<String> texts(JsonNode array) {
        assertNotNull(array, "field is missing");
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }
}
