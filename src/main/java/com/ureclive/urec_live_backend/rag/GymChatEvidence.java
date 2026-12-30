package com.ureclive.urec_live_backend.rag;

import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.EquipmentStatuses;
import com.ureclive.urec_live_backend.entity.Exercise;
import com.ureclive.urec_live_backend.entity.Gym;
import com.ureclive.urec_live_backend.repository.EquipmentRepository;
import com.ureclive.urec_live_backend.repository.ExerciseRepository;
import com.ureclive.urec_live_backend.repository.GymRepository;
import com.ureclive.urec_live_backend.service.GymAccessService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class GymChatEvidence {
    public record Evidence(String title, String checkedAt, String text) {}
    private record Ranked<T>(T value, int score) {}

    private static final Pattern TRAINING = Pattern.compile(
            "\\b(workouts?|exercises?|strength|cardio|mobility|stretch(?:ing)?|routine|muscles?|sets|reps|train|training)\\b");
    private static final Pattern EQUIPMENT = Pattern.compile(
            "\\b(equipment|machines?|available|availability|free|occupied|in use|out of order|racks?|benches|dumbbells?|barbells?|cables?)\\b");
    private static final Set<String> STOP_WORDS = Set.of(
            "can", "what", "how", "with", "for", "the", "any", "are", "now", "right",
            "use", "workout", "exercise", "machine", "equipment", "available", "free",
            "gym", "urec", "need", "good", "have", "you", "that", "this", "there", "about",
            "open", "close", "time", "today", "hour", "tell", "show", "class", "center");

    private final GymAccessService access;
    private final GymRepository gyms;
    private final EquipmentRepository equipment;
    private final ExerciseRepository exercises;

    public GymChatEvidence(GymAccessService access, GymRepository gyms, EquipmentRepository equipment,
                           ExerciseRepository exercises) {
        this.access = access;
        this.gyms = gyms;
        this.equipment = equipment;
        this.exercises = exercises;
    }

    @Transactional(readOnly = true)
    public List<Evidence> find(String query) {
        var user = access.user();
        return find(query, user.getConnectedGymId(), user.getId());
    }

    @Transactional(readOnly = true)
    public List<Evidence> findPublic(String query) {
        return find(query, null, null);
    }

    private List<Evidence> find(String query, Long gymId, Long ownerId) {
        var gym = gymId == null ? Optional.<Gym>empty() : gyms.findById(gymId).filter(Gym::isActive);

        String question = query.toLowerCase(Locale.ROOT);
        Set<String> terms = words(question);
        terms.removeAll(STOP_WORDS);
        if (terms.contains("leg")) terms.addAll(Set.of("quad", "hamstring", "glute", "calf"));
        if (terms.contains("core")) terms.add("abs");
        if (terms.contains("pull")) terms.addAll(Set.of("back", "bicep"));
        if (terms.contains("push")) terms.addAll(Set.of("chest", "tricep", "shoulder"));

        var visibleExercises = new ArrayList<>(exercises.findAllByOwnerIdIsNullAndArchivedFalseOrderByNameAsc());
        if (ownerId != null) visibleExercises.addAll(exercises.findByArchivedFalseAndOwnerId(ownerId));
        var catalog = visibleExercises.stream()
                .map(exercise -> new Ranked<>(exercise, exerciseScore(exercise, terms)))
                .toList();
        var machines = gym.stream().flatMap(value -> equipment.findAllByDeletedFalseAndGymId(value.getId()).stream())
                .map(machine -> new Ranked<>(machine, machineScore(machine, terms)))
                .toList();

        boolean training = TRAINING.matcher(question).find() || catalog.stream().anyMatch(row -> row.score() > 0);
        boolean machineQuestion = EQUIPMENT.matcher(question).find() || machines.stream().anyMatch(row -> row.score() > 0);
        if (!training && !machineQuestion) return List.of();

        String checkedAt = Instant.now().toString();
        var result = new ArrayList<Evidence>();
        if (training) {
            var ranked = select(catalog, 18);
            if (!ranked.isEmpty()) {
                result.add(new Evidence("Exercise catalog", checkedAt,
                        "Selected visible catalog entries; this is a sample, not an exhaustive list.\n"
                        + ranked.stream().map(GymChatEvidence::exerciseLine).collect(Collectors.joining("\n"))));
            }
        }
        if (gym.isEmpty()) return List.copyOf(result);
        var ranked = select(machines, 30);
        String rows = ranked.stream().map(this::machineLine).collect(Collectors.joining("\n"));
        String scope = ranked.size() < machines.size()
                ? "Showing " + ranked.size() + " of " + machines.size() + " inventory entries, prioritized by relevance."
                : "Showing all " + machines.size() + " tracked inventory entries.";
        result.add(new Evidence("Connected gym equipment", checkedAt,
                "Gym: " + gym.get().getName() + ". " + scope + "\n" + rows));
        return List.copyOf(result);
    }

    private static <T> List<T> select(List<Ranked<T>> rows, int limit) {
        return rows.stream().sorted(Comparator.comparingInt(Ranked<T>::score).reversed())
                .limit(limit).map(Ranked::value).toList();
    }

    private static int exerciseScore(Exercise exercise, Set<String> terms) {
        return 3 * matches(exercise.getName(), terms) + 2 * matches(exercise.getMuscleGroup(), terms)
                + matches(exercise.getSecondaryMuscles(), terms) + matches(exercise.getEquipmentType(), terms)
                + matches(exercise.getTrainingType(), terms);
    }

    private static int machineScore(Equipment machine, Set<String> terms) {
        return 4 * matches(machine.getName(), terms)
                + machine.getExercises().stream().filter(GymChatEvidence::publicExercise)
                        .mapToInt(exercise -> exerciseScore(exercise, terms)).max().orElse(0);
    }

    private static boolean publicExercise(Exercise exercise) {
        return exercise.getOwnerId() == null && !exercise.getArchived();
    }

    private static Set<String> words(String text) {
        return Arrays.stream(Objects.toString(text, "").toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                .filter(word -> word.length() >= 3)
                .map(word -> word.endsWith("s") && !word.endsWith("ss") && word.length() > 3
                        ? word.substring(0, word.length() - 1) : word)
                .collect(Collectors.toSet());
    }

    private static int matches(String text, Set<String> terms) {
        return (int) words(text).stream().filter(terms::contains).count();
    }

    private static String exerciseLine(Exercise exercise) {
        return "- id=%s | %s | %s | %s | %s | %s".formatted(exercise.getId(), exercise.getName(), exercise.getMuscleGroup(),
                exercise.getEquipmentType(), exercise.getTrainingType(),
                excerpt(exercise.getInstructions()));
    }

    private static String excerpt(String instructions) {
        if (instructions == null) return "";
        return instructions.substring(0, Math.min(450, instructions.length())).replaceAll("\\s+", " ");
    }

    private String machineLine(Equipment machine) {
        String linked = machine.getExercises().stream().filter(GymChatEvidence::publicExercise)
                .map(Exercise::getName).sorted().limit(12).collect(Collectors.joining(", "));
        return "- id=%s | %s | %s%s%s".formatted(machine.getId(), machine.getName(),
                EquipmentStatuses.isOutOfOrder(machine.getStatus())
                        ? "Temporarily out of order (marked by gym admins); no live availability"
                        : "inventory only; no live availability",
                machine.getFloorLabel() == null ? "" : " | " + machine.getFloorLabel(),
                linked.isEmpty() ? "" : " | linked exercises: " + linked);
    }
}
