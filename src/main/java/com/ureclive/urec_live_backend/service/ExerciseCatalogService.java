package com.ureclive.urec_live_backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.entity.*;
import com.ureclive.urec_live_backend.repository.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@org.springframework.stereotype.Service
public class ExerciseCatalogService {
    static final Set<String> TRAINING_TYPES = Set.of("STRENGTH", "CARDIO", "MOBILITY", "STRETCHING");
    // Done without gym equipment, so the "At my gym" filter keeps them at any gym
    static final Set<String> EQUIPMENT_FREE_TRAINING_TYPES = Set.of("MOBILITY", "STRETCHING");

    private final ExerciseRepository exercises;
    private final GymAccessService access;

    private final GymExerciseCatalogRepository metadata;
    private final GymRepository gyms;

    @Value("${app.exercise-catalog.public-gym-name:UREC}")
    private String publicGymName;

    public ExerciseCatalogService(
            ExerciseRepository e,
            GymAccessService a,
            GymExerciseCatalogRepository metadata,
            GymRepository gyms) {
        this.metadata = metadata;
        this.gyms = gyms;
        exercises = e;
        access = a;
    }

    public record ExerciseDto(
            Long id,
            String name,
            String muscleGroup,
            List<String> secondaryMuscles,
            String equipmentType,
            String trainingType,
            String loggingMode,
            String instructions,
            String gifUrl,
            boolean custom,
            JsonNode catalog) {
        static ExerciseDto from(Exercise e) {
            return from(e, null);
        }

        static ExerciseDto from(Exercise e, GymExerciseCatalog metadata) {
            return new ExerciseDto(
                    e.getId(),
                    e.getName(),
                    e.getMuscleGroup(),
                    e.getSecondaryMuscles() == null || e.getSecondaryMuscles().isBlank()
                            ? List.of()
                            : Arrays.stream(e.getSecondaryMuscles().split(","))
                                    .map(String::trim)
                                    .filter(s -> !s.isBlank())
                                    .toList(),
                    e.getEquipmentType(),
                    e.getTrainingType(),
                    e.getLoggingMode(),
                    e.getInstructions(),
                    e.getGifUrl(),
                    e.getOwnerId() != null,
                    metadata == null ? null : metadata.getDetails());
        }
    }

    public record Input(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 150)
                    String name,
            @jakarta.validation.constraints.NotBlank String muscleGroup,
            @jakarta.validation.constraints.NotBlank String equipmentType,
            @jakarta.validation.constraints.NotBlank String trainingType,
            @jakarta.validation.constraints.NotBlank String loggingMode,
            @jakarta.validation.constraints.Size(max = 2000) String instructions) {}

    @Transactional(readOnly = true)
    public Page<ExerciseDto> list(
            String search,
            String muscleGroup,
            String equipmentType,
            String trainingType,
            boolean atMyGym,
            int page,
            int size) {
        if (page < 0 || size < 1 || size > 200)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page size");
        var user = access.catalogViewer();
        Long viewerId = user == null ? null : user.getId();
        Long gymId = user == null ? null : user.getConnectedGymId();
        var catalog = metadataFor(user);
        boolean includeEquipment = equipmentVisible(user);
        var all =
                exercises.findAll().stream()
                        .filter(
                                e ->
                                        !e.getArchived()
                                                && (e.getOwnerId() == null
                                                        || e.getOwnerId().equals(viewerId)))
                        .filter(
                                e ->
                                        muscleGroup.isBlank()
                                                || (e.getMuscleGroup().equalsIgnoreCase(muscleGroup)
                                                        || (muscleGroup.equalsIgnoreCase("Core")
                                                                && e.getMuscleGroup()
                                                                        .equalsIgnoreCase("Abs"))
                                                        || (muscleGroup.equalsIgnoreCase("Quads")
                                                                && e.getMuscleGroup()
                                                                        .equalsIgnoreCase("Legs"))))
                        .filter(
                                e ->
                                        equipmentType.isBlank()
                                                || equipmentType.equalsIgnoreCase(
                                                        e.getEquipmentType()))
                        .filter(
                                e ->
                                        trainingType.isBlank()
                                                || trainingType.equalsIgnoreCase(
                                                        e.getTrainingType()))
                        .filter(
                                e ->
                                        !atMyGym
                                                || (gymId != null
                                                        && (isEquipmentFree(e)
                                                        || e.getEquipment().stream()
                                                                .anyMatch(
                                                                        m ->
                                                                                !m.isDeleted()
                                                                                        && Objects
                                                                                                .equals(
                                                                                                        m
                                                                                                                .getGymId(),
                                                                                                        gymId)))))
                        .map(
                                e ->
                                        ExerciseDto.from(
                                                e,
                                                e.getOwnerId() == null
                                                        ? catalog.get(e.getId())
                                                        : null))
                        .map(e -> forViewer(e, includeEquipment))
                        .filter(e -> matchesSearch(e, search))
                        .sorted(
                                Comparator.comparing(
                                        ExerciseDto::name, String.CASE_INSENSITIVE_ORDER))
                        .toList();
        int from = (int) Math.min((long) page * size, all.size());
        return new PageImpl<>(
                all.subList(from, Math.min(from + size, all.size())),
                PageRequest.of(page, size),
                all.size());
    }

    private static boolean isEquipmentFree(Exercise e) {
        return e.getTrainingType() != null
                && EQUIPMENT_FREE_TRAINING_TYPES.contains(e.getTrainingType().toUpperCase(Locale.ROOT));
    }

    @Transactional(readOnly = true)
    public ExerciseDto get(Long id) {
        var e = visible(id);
        Long gymId = catalogGymId(access.catalogViewer());
        var row =
                e.getOwnerId() == null && gymId != null
                        ? metadata.findByGymIdAndExerciseId(gymId, id).orElse(null)
                        : null;
        return forViewer(ExerciseDto.from(e, row), equipmentVisible(access.catalogViewer()));
    }

    // Exercise definitions are shared; physical equipment belongs to the connected gym.
    private Long catalogGymId(User viewer) {
        return gyms.findByName(publicGymName).filter(Gym::isActive).map(Gym::getId).orElse(null);
    }

    private boolean equipmentVisible(User viewer) {
        return viewer != null && viewer.getConnectedGymId() != null
                && Objects.equals(viewer.getConnectedGymId(), catalogGymId(viewer));
    }

    private ExerciseDto forViewer(ExerciseDto dto, boolean includeEquipment) {
        if (dto.catalog() == null) return dto;
        if (includeEquipment) return dto;
        var details = dto.catalog().deepCopy();
        if (details instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
            object.putArray("equipment");
        }
        return new ExerciseDto(dto.id(), dto.name(), dto.muscleGroup(), dto.secondaryMuscles(),
                dto.equipmentType(), dto.trainingType(), dto.loggingMode(), dto.instructions(),
                dto.gifUrl(), dto.custom(), details);
    }

    private Map<Long, GymExerciseCatalog> metadataFor(User viewer) {
        Long gymId = catalogGymId(viewer);
        if (gymId == null) return Map.of();
        var result = new HashMap<Long, GymExerciseCatalog>();
        for (var row : metadata.findAllByGymId(gymId)) result.put(row.getExerciseId(), row);
        return result;
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    private boolean matchesSearch(ExerciseDto e, String search) {
        var query = normalize(search);
        if (normalize(e.name()).contains(query)) return true;
        if (e.catalog() != null) {
            if (normalize(e.catalog().path("name").asText()).contains(query)) return true;
            for (var alias : e.catalog().path("aliases")) {
                if (normalize(alias.asText()).contains(query)) return true;
            }
        }
        return false;
    }

    private Exercise visible(Long id) {
        var e =
                exercises
                        .findById(id)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (e.getOwnerId() != null) {
            var viewer = access.catalogViewer();
            if (viewer == null || !e.getOwnerId().equals(viewer.getId()))
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return e;
    }

    private Exercise owned(Long id) {
        var e = visible(id);
        if (!Objects.equals(e.getOwnerId(), access.user().getId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return e;
    }

    private void fill(Exercise e, Input i) {
        if (i.name() == null
                || i.name().isBlank()
                || i.name().length() > 150
                || i.muscleGroup() == null
                || i.muscleGroup().isBlank()
                || i.muscleGroup().length() > 50
                || i.equipmentType() == null
                || i.equipmentType().isBlank()
                || i.equipmentType().length() > 50
                || !TRAINING_TYPES.contains(i.trainingType() == null ? "" : i.trainingType())
                || !Set.of("WEIGHT_REPS", "REPS", "DURATION", "DISTANCE_DURATION")
                        .contains(i.loggingMode() == null ? "" : i.loggingMode())
                || (i.instructions() != null && i.instructions().length() > 2000))
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Supply a name, muscle group, equipment, training type and valid logging mode");
        boolean duplicate =
                exercises.findAll().stream()
                        .anyMatch(
                                x ->
                                        !x.getArchived()
                                                && Objects.equals(x.getOwnerId(), e.getOwnerId())
                                                && !Objects.equals(x.getId(), e.getId())
                                                && x.getName().equalsIgnoreCase(i.name().trim()));
        if (duplicate)
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "An exercise with this name already exists");
        e.setName(i.name().trim());
        e.setMuscleGroup(i.muscleGroup().trim());
        e.setEquipmentType(i.equipmentType().trim());
        e.setTrainingType(i.trainingType());
        e.setLoggingMode(i.loggingMode());
        e.setInstructions(i.instructions());
    }

    public ExerciseDto create(Input i) {
        var e = new Exercise();
        e.setOwnerId(access.user().getId());
        fill(e, i);
        return ExerciseDto.from(exercises.save(e));
    }

    public ExerciseDto update(Long id, Input i) {
        var e = owned(id);
        if (!Objects.equals(e.getLoggingMode(), i.loggingMode()))
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Create a new exercise to change its logging mode");
        fill(e, i);
        return ExerciseDto.from(exercises.save(e));
    }

    public void archive(Long id) {
        var e = owned(id);
        e.setArchived(true);
        exercises.save(e);
    }
}
