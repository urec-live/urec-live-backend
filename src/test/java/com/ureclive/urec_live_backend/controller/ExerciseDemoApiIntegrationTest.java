package com.ureclive.urec_live_backend.controller;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.Exercise;
import com.ureclive.urec_live_backend.entity.GymExerciseCatalog;
import com.ureclive.urec_live_backend.repository.ExerciseRepository;
import com.ureclive.urec_live_backend.repository.GymExerciseCatalogRepository;
import com.ureclive.urec_live_backend.repository.GymRepository;
import com.ureclive.urec_live_backend.repository.UserRepository;
import com.ureclive.urec_live_backend.service.MediaStorage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * The 3D exercise demos: the public pictures, and the {@code demo} field on every response that
 * describes an exercise. Uses the real manifest, so it also covers the demos that are live.
 */
class ExerciseDemoApiIntegrationTest extends ApiIntegrationTestSupport {

    private static final String KEY = "barbell-back-squat";
    private static final String CHAT_PHOTO = "chat-media/6f1c5a52-1111-2222-3333-444455556666.jpg";
    private static final byte[] PRIVATE = "a member's private photo".getBytes();

    @Autowired private MediaStorage storage;
    @Autowired private ExerciseRepository exercises;
    @Autowired private GymExerciseCatalogRepository catalog;
    @Autowired private GymRepository gyms;
    @Autowired private UserRepository users;

    private final List<String> stored = new ArrayList<>();
    private Exercise squat;
    private GymExerciseCatalog squatRow;
    private String member;

    @BeforeEach
    void aSquatFromTheCatalog() {
        member = tokenFor("demo_member", "ROLE_USER");
        squat = exercises.save(new Exercise("XD Squat with its own name", "Quads", null));
        squatRow = catalog.save(new GymExerciseCatalog(gyms.findByName("UREC").orElseThrow().getId(), squat.getId(),
                KEY, "Barbell Back Squat", objectMapper.createObjectNode()));
    }

    @AfterEach
    void cleanUp() {
        catalog.delete(squatRow);
        squat.setArchived(true);
        exercises.save(squat);
        stored.forEach(storage::delete);
    }

    private void store(String key, byte[] bytes) {
        storage.put(key, bytes, "image/webp");
        stored.add(key);
    }

    private Equipment rack(String code, Exercise... linked) {
        Equipment rack = machine(code, "XD Squat Rack 1", false);
        rack.setExercises(new HashSet<>(List.of(linked)));
        return equipmentRepository.save(rack);
    }

    private static List<String> filesInTheManifest() throws Exception {
        List<String> files = new ArrayList<>();
        JsonNode manifest = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(new ClassPathResource("exercise-demos/manifest.json").getInputStream());
        for (JsonNode demo : manifest.get("demos")) {
            for (JsonNode view : demo.get("views")) {
                files.add(view.get("file").asText());
                files.add(view.get("poster").asText());
            }
        }
        return files;
    }

    // ── The pictures ────────────────────────────────────────────────────────

    @Test
    void everyPictureInTheManifestIsPublicAndCachedForGood() throws Exception {
        for (String file : filesInTheManifest()) {
            byte[] picture = ("picture " + file).getBytes();
            store("exercise-demos/" + file, picture);

            mvc.perform(get("/api/exercise-demos/" + file))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/webp"))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=31536000, public, immutable"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(content().bytes(picture));
        }
    }

    @Test
    void aPictureThatIsntStoredYetIsNotFoundAndNotRemembered() throws Exception {
        String file = filesInTheManifest().get(0);

        mvc.perform(get("/api/exercise-demos/" + file))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
    }

    /** Members' chat photos are in the same storage, and this endpoint needs no sign-in. */
    @ParameterizedTest
    @ValueSource(strings = {
        "/api/exercise-demos/" + CHAT_PHOTO,
        "/api/exercise-demos/../" + CHAT_PHOTO,
        "/api/exercise-demos/%2E%2E/" + CHAT_PHOTO,
        "/api/exercise-demos/..%2Fchat-media/6f1c5a52-1111-2222-3333-444455556666.jpg",
        "/api/exercise-demos/" + KEY + "/..%2F..%2Fchat-media%2F6f1c5a52-1111-2222-3333-444455556666.jpg",
        "/api/exercise-demos/" + KEY + "/not-in-the-manifest-12345678.webp",
        "/api/exercise-demos/" + KEY + "/side-1a3dbb0f.webp.bak",
        "/api/exercise-demos/" + KEY,
        "/api/exercise-demos/",
    })
    void nothingElseInStorageCanBeReached(String address) throws Exception {
        store(CHAT_PHOTO, PRIVATE);
        store("exercise-demos/" + KEY + "/not-in-the-manifest-12345678.webp", PRIVATE);

        var response = mvc.perform(get(URI.create(address))).andReturn().getResponse();

        assertTrue(List.of(400, 401, 404).contains(response.getStatus()), address + " gave " + response.getStatus());
        assertFalse(new String(response.getContentAsByteArray()).contains(new String(PRIVATE)), address);
    }

    @Test
    void withoutSigningInThePicturesCanOnlyBeRead() throws Exception {
        String address = "/api/exercise-demos/" + filesInTheManifest().get(0);

        mvc.perform(post(address)).andExpect(status().isUnauthorized());
        mvc.perform(put(address)).andExpect(status().isUnauthorized());
        mvc.perform(delete(address)).andExpect(status().isUnauthorized());
    }

    // ── The exercise library ────────────────────────────────────────────────

    @Test
    void theLibraryAndTheExercisePageCarryTheDemo() throws Exception {
        getAs(member, "/api/exercises/" + squat.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo.lead").value("side"))
                .andExpect(jsonPath("$.demo.loopMs").value(7000))
                .andExpect(jsonPath("$.demo.views[*].view", contains("front", "side", "back")))
                .andExpect(jsonPath("$.demo.views[*].label", contains("Front", "Side", "Back")))
                .andExpect(jsonPath("$.demo.views[1].url").value(matchesPattern("/api/exercise-demos/barbell-back-squat/side-[0-9a-f]{8}\\.webp")))
                .andExpect(jsonPath("$.demo.views[1].posterUrl").value(matchesPattern("/api/exercise-demos/barbell-back-squat/side-poster-[0-9a-f]{8}\\.webp")));
        // Signed out too: guests see the library
        mvc.perform(get("/api/exercises").param("search", squat.getName()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].demo.views", hasSize(3)));
    }

    @Test
    void withoutACatalogRowItsNameFindsTheDemo() throws Exception {
        // DataInitializer's own exercises have no catalog row in this database
        mvc.perform(get("/api/exercises/" + exercises.findByNameIgnoreCase("Lat Pulldown").orElseThrow().getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo.loopMs").value(10000));
        mvc.perform(get("/api/exercises/" + exercises.findByNameIgnoreCase("Leg Press").orElseThrow().getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo").value(nullValue()));
    }

    @Test
    void aMembersOwnSquatGetsNoDemo() throws Exception {
        Exercise own = new Exercise("Squat", "Quads", null);
        own.setOwnerId(users.findByUsername("demo_member").orElseThrow().getId());
        own = exercises.save(own);
        try {
            getAs(member, "/api/exercises/" + own.getId())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.custom").value(true))
                    .andExpect(jsonPath("$.demo").value(nullValue()));
        } finally {
            exercises.delete(own);
        }
    }

    @Test
    void aGifSetByAnAdminTakesThePlaceOfTheDemo() throws Exception {
        squat.setGifUrl("https://media.example.com/squat.gif");
        exercises.save(squat);

        mvc.perform(get("/api/exercises/" + squat.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gifUrl").value("https://media.example.com/squat.gif"))
                .andExpect(jsonPath("$.demo").value(nullValue()));
    }

    // ── A machine's exercises, and "Call staff" ─────────────────────────────

    /** These endpoints used to return the entity itself, and apps on people's phones read its fields. */
    @Test
    void aMachinesExercisesKeepEveryFieldAndGainTheDemo() throws Exception {
        squat.setSecondaryMuscles("Glutes, Calves");
        squat.setInstructions("Keep the whole foot on the floor.");
        squat.setMuscleGroup("XDQuads");
        squat = exercises.save(squat);
        Exercise plain = exercises.save(new Exercise("XD Something without a demo", "XDQuads", null));
        Equipment rack = rack("XD-RACK", squat, plain);

        for (String url : List.of("/api/machines/" + rack.getId() + "/exercises", "/api/machines/code/XD-RACK/exercises",
                "/api/machines/exercises/muscle/XDQuads")) {
            JsonNode list = objectMapper.readTree(getAs(member, url).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            assertEquals(2, list.size(), url);
            for (JsonNode item : list) {
                Exercise saved = item.get("id").asLong() == squat.getId() ? squat : plain;
                var older = ((com.fasterxml.jackson.databind.node.ObjectNode) item.deepCopy());
                JsonNode demo = older.remove("demo");
                assertEquals(objectMapper.readTree(objectMapper.writeValueAsString(saved)), older, url);
                assertEquals(saved == squat ? 3 : 0, demo.path("views").size(), url);
            }
        }
    }

    @Test
    void callingStaffShowsTheDemoAndOlderAppsPlayItsLeadView() throws Exception {
        Equipment rack = rack("XD-HELP", squat);

        String json = mvc.perform(json(post("/api/help-requests").header(HttpHeaders.AUTHORIZATION, bearer(member)),
                        fields("equipmentId", rack.getId())).header("X-Forwarded-Proto", "https"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.demos[0].demo.views", hasSize(3)))
                .andExpect(jsonPath("$.demos[0].gifUrl").value(matchesPattern("https://localhost/api/exercise-demos/barbell-back-squat/side-[0-9a-f]{8}\\.webp")))
                .andExpect(jsonPath("$.demos[0].gifPlaceholder").value(false))
                .andExpect(jsonPath("$.demos[0].videoPlaceholder").value(true))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/help-requests/" + objectMapper.readTree(json).get("id").asLong() + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, bearer(member))).andExpect(status().isOk());
    }
}
