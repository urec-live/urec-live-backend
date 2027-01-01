package com.ureclive.urec_live_backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.dto.ExerciseDemo;
import com.ureclive.urec_live_backend.entity.Exercise;
import com.ureclive.urec_live_backend.repository.GymExerciseCatalogRepository;
import com.ureclive.urec_live_backend.repository.GymExerciseCatalogRepository.ExerciseKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The 3D demonstrations of exercises. {@code exercise-demos/manifest.json} lists the approved ones, so
 * a demo goes live by being added there; the pictures themselves are in {@link MediaStorage} under
 * {@value #STORAGE_PREFIX}, put there by the app repository's {@code tools/exercise-demos/publish.py}.
 */
@Service
public class ExerciseDemoService {

    static final String STORAGE_PREFIX = "exercise-demos/";
    static final String URL_PREFIX = "/api/exercise-demos/";

    /** One approved demo. {@code names} are the exercise's name and aliases that no other exercise shares. */
    private record Entry(String key, List<String> names, String lead, int loopMs, List<Files> views) {}

    /** {@code file} and {@code poster} are paths below the storage prefix: {@code <key>/<view>-<hash>.webp}. */
    private record Files(String view, String label, String file, String poster) {}

    private record Manifest(List<Entry> demos) {}

    private final GymExerciseCatalogRepository catalog;
    private final MediaStorage storage;
    private final String publicGymName;

    private final Map<String, ExerciseDemo> byKey = new HashMap<>();
    private final Map<String, ExerciseDemo> byName = new HashMap<>();
    /** Everything the public endpoint may serve. Members' chat photos are in the same storage. */
    private final Set<String> files = new HashSet<>();

    public ExerciseDemoService(
            GymExerciseCatalogRepository catalog,
            MediaStorage storage,
            ObjectMapper mapper,
            @Value("${app.exercise-demos.manifest:classpath:exercise-demos/manifest.json}") Resource manifest,
            @Value("${app.exercise-catalog.public-gym-name:UREC}") String publicGymName)
            throws IOException {
        this.catalog = catalog;
        this.storage = storage;
        this.publicGymName = publicGymName;
        try (var in = manifest.getInputStream()) {
            mapper.readValue(in, Manifest.class).demos().forEach(this::add);
        }
    }

    private void add(Entry entry) {
        ExerciseDemo demo = new ExerciseDemo(entry.lead(), entry.loopMs(), entry.views().stream()
                .map(v -> new ExerciseDemo.View(v.view(), v.label(), URL_PREFIX + v.file(), URL_PREFIX + v.poster()))
                .toList());
        if (demo.views().stream().noneMatch(v -> v.view().equals(demo.lead()))) {
            throw new IllegalStateException("The demo of " + entry.key() + " has no view \"" + demo.lead() + "\"");
        }
        claim(byKey, entry.key(), demo);
        entry.names().forEach(name -> claim(byName, ExerciseCatalogService.normalize(name), demo));
        entry.views().forEach(v -> files.addAll(List.of(v.file(), v.poster())));
    }

    /** A demo on the wrong exercise can hurt someone, so two demos can't claim the same key or name. */
    private static void claim(Map<String, ExerciseDemo> demos, String key, ExerciseDemo demo) {
        ExerciseDemo other = demos.put(key, demo);
        if (other != null && other != demo) {
            throw new IllegalStateException("Two exercise demos are for \"" + key + "\"");
        }
    }

    /** The demos these exercises have, by exercise id. Looks up all their catalog keys in one query. */
    public Map<Long, ExerciseDemo> forExercises(Collection<Exercise> exercises) {
        if (exercises.isEmpty()) return Map.of();
        Map<Long, String> keys = catalog
                .findKeys(publicGymName, exercises.stream().map(Exercise::getId).toList()).stream()
                .collect(Collectors.toMap(ExerciseKey::getExerciseId, ExerciseKey::getExerciseKey));
        Map<Long, ExerciseDemo> demos = new HashMap<>();
        for (Exercise exercise : exercises) {
            ExerciseDemo demo = forExercise(exercise, keys.get(exercise.getId()));
            if (demo != null) demos.put(exercise.getId(), demo);
        }
        return demos;
    }

    /**
     * The exercise's demo, or null. Its catalog key decides; without one (a database the catalog
     * wasn't imported into) its name does. Members' own exercises never get one, and a real GIF set by
     * an admin wins over it.
     */
    ExerciseDemo forExercise(Exercise exercise, String catalogKey) {
        if (exercise.getOwnerId() != null) return null;
        ExerciseDemo demo = catalogKey != null
                ? byKey.get(catalogKey)
                : byName.get(ExerciseCatalogService.normalize(exercise.getName()));
        return demo == null || HelpDemoLinks.usableGifUrl(exercise.getGifUrl()) != null ? null : demo;
    }

    /** A demo's picture. Empty for anything the manifest doesn't name, whether or not it is in storage. */
    public Optional<byte[]> read(String key, String file) {
        String path = key + "/" + file;
        return files.contains(path) ? storage.read(STORAGE_PREFIX + path) : Optional.empty();
    }
}
