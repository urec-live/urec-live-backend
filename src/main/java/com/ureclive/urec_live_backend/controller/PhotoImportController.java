package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.entity.*;
import com.ureclive.urec_live_backend.repository.*;
import com.ureclive.urec_live_backend.service.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin/floor-plans/{id}")
@PreAuthorize("hasAuthority('ADMIN') or hasAuthority('ROLE_ADMIN')")
public class PhotoImportController {
    private final FloorPlanRepository floors;
    private final EquipmentRepository machines;
    private final ExerciseRepository exercises;
    private final EquipmentPlacementRepository positions;
    private final EquipmentPlacements placementService;
    private final UrecAdminScope scope;
    private final FloorLayoutValidator validator;

    public PhotoImportController(FloorPlanRepository floors, EquipmentRepository machines, ExerciseRepository exercises,
            EquipmentPlacementRepository positions, EquipmentPlacements placementService, UrecAdminScope scope,
            FloorLayoutValidator validator) {
        this.floors = floors;
        this.machines = machines;
        this.exercises = exercises;
        this.positions = positions;
        this.placementService = placementService;
        this.scope = scope;
        this.validator = validator;
    }

    public record Movement(String name, String muscleGroup, String secondaryMuscles, String equipmentType,
            String trainingType, String loggingMode, String movementPattern, String instructions) {
        static Movement from(Exercise e) {
            return new Movement(e.getName(), e.getMuscleGroup(), e.getSecondaryMuscles(), e.getEquipmentType(),
                    e.getTrainingType(), e.getLoggingMode(), e.getMovementPattern(), e.getInstructions());
        }
    }
    public record Type(String key, Long equipmentId, String name, String manufacturer, String model, String category,
                       List<Movement> exercises) {}
    public record Pin(String typeKey, int copy, Double floorX, Double floorY, int floorSize, String assetTag, boolean confirmed) {}
    public record Draft(String revision, List<Type> types, List<Pin> pins, List<String> removed) {}
    public record Context(Long gymId, String revision, List<Type> catalog, List<Pin> existing,
                          List<String> occupied, List<Movement> movements) {}
    public record Summary(int created, int matched, int added, int moved, int removed, List<String> metadataChanges) {}

    private FloorPlan floor(Long id, boolean lock) {
        var floor = (lock ? floors.findLockedByIdAndActiveTrue(id) : floors.findByIdAndActiveTrue(id))
                .filter(f -> !f.isIllustrative()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        scope.require(floor.getGymId());
        return floor;
    }

    @GetMapping("/import-context")
    @Transactional(readOnly = true)
    public Context context(@PathVariable Long id) {
        return snapshot(floor(id, false));
    }

    private Context snapshot(FloorPlan f) {
        var catalog = machines.findAllByDeletedFalseAndGymId(f.getGymId()).stream()
                .sorted(Comparator.comparing(Equipment::getId))
                .map(e -> new Type("db-" + e.getId(), e.getId(), e.getName(), e.getManufacturer(), e.getModel(),
                        e.getCategory(), e.getExercises().stream().filter(x -> x.getOwnerId() == null && !x.getArchived())
                        .sorted(Comparator.comparing(Exercise::getId)).map(Movement::from).toList())).toList();
        var old = new ArrayList<Pin>();
        var occupied = new ArrayList<String>();
        if (!catalog.isEmpty()) {
            for (var p : positions.findAllByEquipmentIdIn(catalog.stream().map(Type::equipmentId).toList())) {
                String key = "db-" + p.getEquipmentId();
                if (f.getId().equals(p.getFloorPlanId())) {
                    old.add(new Pin(key, p.getCopyNumber(), p.getFloorX(), p.getFloorY(),
                            Objects.requireNonNullElse(p.getFloorSize(), 40), p.getAssetTag(), false));
                } else occupied.add(key + "#" + p.getCopyNumber());
            }
        }
        old.sort(Comparator.comparing(Pin::typeKey).thenComparingInt(Pin::copy));
        Collections.sort(occupied);
        var movements = exercises.findAllByOwnerIdIsNullAndArchivedFalseOrderByNameAsc().stream().map(Movement::from).toList();
        try {
            var data = List.of(f.getId(), f.getWidth(), f.getHeight(), String.valueOf(f.getLayout()), catalog, old, occupied, movements);
            String revision = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(data.toString().getBytes(StandardCharsets.UTF_8)));
            return new Context(f.getGymId(), revision, catalog, old, occupied, movements);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    @PostMapping("/validate-import")
    @Transactional(readOnly = true)
    public Summary validate(@PathVariable Long id, @RequestBody Draft draft) {
        return process(floor(id, false), draft, false);
    }

    @PostMapping("/publish-import")
    @Transactional
    public Summary publish(@PathVariable Long id, @RequestBody Draft draft) {
        return process(floor(id, true), draft, true);
    }

    private static String norm(String s) {
        return s == null ? "" : s.strip().toLowerCase(Locale.ROOT);
    }
    private static boolean valid(String s) {
        return !norm(s).isEmpty() && s.length() <= 255;
    }
    private void check(boolean ok, String message) { validator.check(ok, message); }

    private Summary process(FloorPlan floor, Draft draft, boolean save) {
        Context ctx = snapshot(floor);
        if (!ctx.revision.equals(draft.revision))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The published floor or catalog changed. Reconcile the draft first.");
        check(draft.types != null && draft.pins != null && draft.removed != null && !draft.pins.isEmpty()
                && draft.pins.size() <= 1000 && draft.types.size() <= draft.pins.size(), "Invalid inventory");
        Map<Long,Type> catalog = ctx.catalog.stream().collect(Collectors.toMap(Type::equipmentId, t -> t));
        Map<String,Type> types = new HashMap<>();
        Set<Long> matched = new HashSet<>();
        Set<String> names = new HashSet<>();
        List<String> changes = new ArrayList<>();
        Map<String,Movement> definitions = new HashMap<>();
        for (Type t : draft.types) {
            check(t != null && valid(t.key) && types.put(t.key,t) == null && valid(t.name)
                    && names.add(norm(t.name)) && t.exercises != null && t.exercises.size() <= 500, "Duplicate or invalid machine type");
            Type prev = catalog.get(t.equipmentId);
            check(t.equipmentId == null || (prev != null && matched.add(t.equipmentId)), "Invalid or repeated catalog match");
            check(ctx.catalog.stream().noneMatch(c -> norm(c.name).equals(norm(t.name)) && !c.equipmentId.equals(t.equipmentId)),
                    "Match the existing catalog entry for " + t.name);
            check(norm(t.manufacturer).length() <= 255 && norm(t.model).length() <= 255 && norm(t.category).length() <= 255,
                    "Metadata too long");
            if (prev == null) check(valid(t.category) && !t.exercises.isEmpty(), "Add category and movement for " + t.name);
            else if (!new Type(prev.key,t.equipmentId,t.name,t.manufacturer,t.model,t.category,t.exercises).equals(prev))
                changes.add(prev.name + " → " + t.name);
            for (Movement m : t.exercises) {
                check(m != null && valid(m.name) && valid(m.muscleGroup) && valid(m.equipmentType)
                        && valid(m.trainingType) && valid(m.loggingMode) && norm(m.movementPattern).length() <= 255
                        && norm(m.instructions).length() <= 2000 && norm(m.secondaryMuscles).length() <= 500, "Incomplete movement for " + t.name);
                var prior = definitions.putIfAbsent(norm(m.name),m);
                check(prior == null || prior.equals(m), "Conflicting movement definitions for " + m.name);
            }
        }
        Map<String,Pin> remaining = ctx.existing.stream().collect(Collectors.toMap(p -> p.typeKey+"#"+p.copy, p -> p));
        Set<String> occupied = new HashSet<>(ctx.occupied);
        Set<String> tags = new HashSet<>();
        Set<String> used = new HashSet<>();
        Set<String> points = new HashSet<>();
        int added = 0, moved = 0;
        for (Pin p : draft.pins) {
            check(p != null && p.confirmed, "Confirm every pin before publishing");
            Type t = types.get(p.typeKey);
            check(t != null && p.copy >= 1 && p.copy <= 999 && p.floorSize >= 20 && p.floorSize <= 160, "Invalid copy or marker size");
            used.add(p.typeKey);
            validator.point(p.floorX,p.floorY,floor.getWidth(),floor.getHeight());
            String key = (t.equipmentId == null ? "new-"+t.key : "db-"+t.equipmentId)+"#"+p.copy;
            check(occupied.add(key) && points.add(p.floorX+","+p.floorY), "Duplicate position or copy for "+t.name);
            check(norm(p.assetTag).isEmpty() || (valid(p.assetTag) && tags.add(norm(p.assetTag))), "Duplicate or invalid asset tag");
            Pin old = remaining.remove(key);
            if (old == null) added++;
            else if (!old.floorX.equals(p.floorX) || !old.floorY.equals(p.floorY) || p.floorSize != old.floorSize) moved++;
        }
        check(used.size() == types.size(), "Unused catalog entries");
        check(remaining.keySet().equals(new HashSet<>(draft.removed)), "Explicitly review all removed placements");
        if (save) persist(floor, draft);
        return new Summary(types.size()-matched.size(), matched.size(), added, moved, remaining.size(), changes);
    }

    private void persist(FloorPlan f, Draft draft) {
        Map<String,Equipment> resolved = new HashMap<>();
        Map<Long,String> names = new HashMap<>();
        var publicExercises = new HashMap<String,Exercise>();
        for (var e : exercises.findAllByOwnerIdIsNullAndArchivedFalseOrderByNameAsc())
            publicExercises.putIfAbsent(norm(e.getName()), e);
        for (Type t : draft.types) {
            Equipment e = t.equipmentId == null ? new Equipment("UREC-"+UUID.randomUUID(),t.name.strip(),"Available",null)
                    : machines.findById(t.equipmentId).orElseThrow();
            e.setGymId(f.getGymId());
            e.setName(t.name.strip());
            e.setCategory(t.category);
            e.setManufacturer(t.manufacturer);
            e.setModel(t.model);
            e.getExercises().removeIf(x -> x.getOwnerId() == null && !x.getArchived());
            for (Movement m : t.exercises) {
                var ex = publicExercises.computeIfAbsent(norm(m.name), key -> {
                    var x = new Exercise(m.name.strip(),m.muscleGroup,null);
                    x.setEquipmentType(m.equipmentType);
                    x.setSecondaryMuscles(m.secondaryMuscles);
                    x.setMovementPattern(m.movementPattern);
                    x.setInstructions(m.instructions);
                    x.setTrainingType(m.trainingType);
                    x.setLoggingMode(m.loggingMode);
                    return exercises.save(x);
                });
                e.getExercises().add(ex);
            }
            machines.save(e);
            resolved.put(t.key,e);
            names.put(e.getId(),e.getName());
        }
        var copies = draft.pins.stream().map(p -> {
            var placement = new EquipmentPlacement(resolved.get(p.typeKey).getId(),p.copy,f.getId(),p.floorX,p.floorY,p.floorSize);
            placement.setAssetTag(p.assetTag);
            return placement;
        }).toList();
        placementService.replaceFloor(f,copies,names);
    }
}
