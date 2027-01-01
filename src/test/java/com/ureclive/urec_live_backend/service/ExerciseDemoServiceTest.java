package com.ureclive.urec_live_backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.dto.ExerciseDemo;
import com.ureclive.urec_live_backend.entity.Exercise;
import com.ureclive.urec_live_backend.repository.GymExerciseCatalogRepository;
import com.ureclive.urec_live_backend.repository.GymExerciseCatalogRepository.ExerciseKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Which exercise gets which 3D demo, and which files the public endpoint may hand out. */
class ExerciseDemoServiceTest {

    private static final String SEEDED_GIF = "https://via.placeholder.com/200x200?text=Squat";

    private final GymExerciseCatalogRepository catalog = mock(GymExerciseCatalogRepository.class);
    private final MediaStorage storage = mock(MediaStorage.class);
    private final ExerciseDemoService demos = service(manifest(
            entry("barbell-back-squat", "side", "Barbell Back Squat", "Back Squat", "Squat"),
            entry("pull-up", "back", "Pull Up", "Pull-Up")));

    private ExerciseDemoService service(Resource manifest) {
        try {
            return new ExerciseDemoService(catalog, storage, new ObjectMapper(), manifest, "UREC");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static Resource manifest(String... entries) {
        return new ByteArrayResource(("{\"demos\":[" + String.join(",", entries) + "]}").getBytes());
    }

    private static String entry(String key, String lead, String... names) {
        String views = List.of("front", "side", "back").stream()
                .map(v -> "{\"view\":\"%s\",\"label\":\"%s\",\"file\":\"%s/%s-1.webp\",\"poster\":\"%s/%s-poster-1.webp\"}"
                        .formatted(v, v.toUpperCase(), key, v, key, v))
                .collect(java.util.stream.Collectors.joining(","));
        return "{\"key\":\"%s\",\"names\":[\"%s\"],\"lead\":\"%s\",\"loopMs\":7000,\"views\":[%s]}"
                .formatted(key, String.join("\",\"", names), lead, views);
    }

    private static Exercise exercise(long id, String name) {
        Exercise exercise = new Exercise(name, "Quads", SEEDED_GIF);
        exercise.setId(id);
        return exercise;
    }

    private static ExerciseKey key(long id, String key) {
        return new ExerciseKey() {
            public Long getExerciseId() { return id; }

            public String getExerciseKey() { return key; }
        };
    }

    // ── Which demo an exercise gets ─────────────────────────────────────────

    @Test
    void theCatalogKeyFindsTheDemoWhateverTheExerciseIsCalled() {
        ExerciseDemo demo = demos.forExercise(exercise(1, "Renamed by staff"), "barbell-back-squat");

        assertEquals("side", demo.lead());
        assertEquals(7000, demo.loopMs());
        assertEquals(List.of("front", "side", "back"), demo.views().stream().map(ExerciseDemo.View::view).toList());
        assertEquals(new ExerciseDemo.View("side", "SIDE",
                "/api/exercise-demos/barbell-back-squat/side-1.webp",
                "/api/exercise-demos/barbell-back-squat/side-poster-1.webp"), demo.leadView());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Barbell Back Squat", "squat", "  BACK   squat ", "Back-Squat"})
    void withoutACatalogKeyItsNameOrAnAliasDoes(String name) {
        assertNotNull(demos.forExercise(exercise(1, name), null));
    }

    @Test
    void anotherExercisesNameNeverOverrulesTheCatalogKey() {
        // A Smith machine squat that staff renamed "Squat" must not show the barbell one
        assertNull(demos.forExercise(exercise(1, "Squat"), "smith-machine-squat"));
        assertNull(demos.forExercise(exercise(1, "Front Squat"), null));
    }

    @Test
    void aMembersOwnExerciseNeverGetsOne() {
        Exercise own = exercise(1, "Squat");
        own.setOwnerId(7L);

        assertNull(demos.forExercise(own, null));
        assertNull(demos.forExercise(own, "barbell-back-squat"));
    }

    @Test
    void aRealGifSetByAnAdminWins() {
        Exercise squat = exercise(1, "Squat");
        squat.setGifUrl("https://media.example.com/squat.gif");

        assertNull(demos.forExercise(squat, "barbell-back-squat"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {SEEDED_GIF, "not a url"})
    void anUnusableGifDoesNot(String gifUrl) {
        Exercise squat = exercise(1, "Squat");
        squat.setGifUrl(gifUrl);

        assertNotNull(demos.forExercise(squat, null));
    }

    @Test
    void aListLooksUpEveryKeyAtOnce() {
        Exercise byKey = exercise(1, "Legs 1"), byName = exercise(2, "Pull-up"), other = exercise(3, "Squat");
        when(catalog.findKeys("UREC", List.of(1L, 2L, 3L)))
                .thenReturn(List.of(key(1, "barbell-back-squat"), key(3, "goblet-squat")));

        Map<Long, ExerciseDemo> found = demos.forExercises(List.of(byKey, byName, other));

        assertEquals(java.util.Set.of(1L, 2L), found.keySet());
        assertEquals("side", found.get(1L).lead());
        assertEquals("back", found.get(2L).lead());
        verify(catalog, times(1)).findKeys(any(), any());
    }

    @Test
    void anEmptyListNeedsNoQuery() {
        assertEquals(Map.of(), demos.forExercises(List.of()));
        verifyNoInteractions(catalog);
    }

    // ── Which files may be handed out ───────────────────────────────────────

    @Test
    void filesInTheManifestComeFromStorage() {
        byte[] loop = {1, 2, 3};
        when(storage.read("exercise-demos/barbell-back-squat/side-1.webp")).thenReturn(Optional.of(loop));

        assertSame(loop, demos.read("barbell-back-squat", "side-1.webp").orElseThrow());
        assertTrue(demos.read("barbell-back-squat", "side-poster-1.webp").isEmpty()); // in the manifest, not stored yet
    }

    @ParameterizedTest
    @CsvSource({
        "barbell-back-squat, side-2.webp",
        "barbell-back-squat, back-1.webp.bak",
        "pull-up, ../barbell-back-squat/side-1.webp",
        "../chat-media, 0b8f1c1e-0000-0000-0000-000000000000.jpg",
        "chat-media, 0b8f1c1e-0000-0000-0000-000000000000.jpg",
        "'', barbell-back-squat/side-1.webp",
        "barbell-back-squat, ''",
    })
    void anythingElseIsNotEvenLookedUp(String key, String file) {
        when(storage.read(anyString())).thenReturn(Optional.of(new byte[] {1}));

        assertTrue(demos.read(key, file).isEmpty());
        verifyNoInteractions(storage);
    }

    // ── The manifest ────────────────────────────────────────────────────────

    @Test
    void twoDemosForTheSameExerciseStopTheStart() {
        assertTrue(assertThrows(IllegalStateException.class, () -> service(manifest(
                        entry("a", "side", "Squat"), entry("b", "side", "squat"))))
                .getMessage().contains("squat"));
        assertThrows(IllegalStateException.class, () -> service(manifest(
                entry("a", "side", "One"), entry("a", "side", "Two"))));
    }

    @Test
    void aDemoWithoutItsLeadViewStopsTheStart() {
        assertTrue(assertThrows(IllegalStateException.class, () -> service(manifest(entry("a", "top", "A"))))
                .getMessage().contains("top"));
    }

    @Test
    void theRealManifestIsComplete() throws Exception {
        Resource real = new ClassPathResource("exercise-demos/manifest.json");
        ExerciseDemoService service = service(real);
        JsonNode entries = new ObjectMapper().readTree(real.getInputStream()).get("demos");
        assertFalse(entries.isEmpty());
        when(storage.read(anyString())).thenReturn(Optional.of(new byte[] {1}));

        for (JsonNode entry : entries) {
            String key = entry.get("key").asText();
            ExerciseDemo demo = service.forExercise(exercise(1, "x"), key);
            List<String> views = demo.views().stream().map(ExerciseDemo.View::view).toList();
            assertTrue(views.equals(List.of("front", "side", "back")) || views.equals(List.of("front", "side", "top")), key + views);
            assertTrue(demo.loopMs() >= 1000, key);
            assertFalse(entry.get("names").isEmpty(), key);
            for (ExerciseDemo.View view : demo.views()) {
                String address = "/api/exercise-demos/" + key + "/" + view.view();
                assertTrue(view.url().matches(address + "-[0-9a-f]{8}\\.webp"), view.url());
                assertTrue(view.posterUrl().matches(address + "-poster-[0-9a-f]{8}\\.webp"), view.posterUrl());
                for (String url : List.of(view.url(), view.posterUrl())) {
                    assertTrue(service.read(key, url.substring(url.lastIndexOf('/') + 1)).isPresent(), url);
                }
            }
        }
    }
}
