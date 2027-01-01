package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.dto.ExerciseDemo;
import com.ureclive.urec_live_backend.dto.FloorPlanResponse;
import com.ureclive.urec_live_backend.dto.MachineDTO;
import com.ureclive.urec_live_backend.dto.MachineExerciseResponse;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.Exercise;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.EquipmentRepository;
import com.ureclive.urec_live_backend.repository.ExerciseRepository;
import com.ureclive.urec_live_backend.repository.FloorPlanRepository;
import com.ureclive.urec_live_backend.service.EquipmentPhotoService;
import com.ureclive.urec_live_backend.service.EquipmentPlacements;
import com.ureclive.urec_live_backend.service.ActivityLogService;
import com.ureclive.urec_live_backend.service.CvAvailabilityService;
import com.ureclive.urec_live_backend.service.ExerciseDemoService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.NonNull;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/machines")
@CrossOrigin(origins = "*")
public class MachineController {

    @Autowired private com.ureclive.urec_live_backend.service.GymAccessService gymAccess;
    @Autowired private EquipmentPlacements placements;
    @Autowired private EquipmentPhotoService photos;
    @Autowired private ExerciseDemoService demos;

    private static final Logger logger = LoggerFactory.getLogger(MachineController.class);
    private final EquipmentRepository equipmentRepository;
    private final ExerciseRepository exerciseRepository;
    private final FloorPlanRepository floorPlanRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final ActivityLogService activityLogService;
    private final CvAvailabilityService cvAvailabilityService;

    @Autowired
    public MachineController(
            EquipmentRepository equipmentRepository,
            ExerciseRepository exerciseRepository,
            FloorPlanRepository floorPlanRepository,
            SimpMessagingTemplate messagingTemplate,
            ActivityLogService activityLogService,
            CvAvailabilityService cvAvailabilityService) {
        this.equipmentRepository = equipmentRepository;
        this.exerciseRepository = exerciseRepository;
        this.floorPlanRepository = floorPlanRepository;
        this.messagingTemplate = messagingTemplate;
        this.activityLogService = activityLogService;
        this.cvAvailabilityService = cvAvailabilityService;
    }

    // ✅ Get all machines
    @GetMapping
    public List<MachineDTO> getAllMachines() {
        logger.info("[GET /api/machines] Fetching all machines");
        Predicate<Long> visible = gymAccess.visibleFilter();
        List<MachineDTO> dtos =
                equipmentRepository.findAllByDeletedFalse().stream()
                        .filter(e -> visible.test(e.getGymId()))
                        .map(this::toMachineDto)
                        .collect(Collectors.toList());
        logger.info("[GET /api/machines] Returned {} machines", dtos.size());
        return dtos;
    }

    // ✅ Get all unique muscle groups
    @GetMapping("/muscle-groups")
    public List<String> getMuscleGroups() {
        logger.info("[GET /api/machines/muscle-groups] Fetching all unique muscle groups");
        List<String> muscleGroups =
                exerciseRepository.findAll().stream()
                        .filter(e -> e.getOwnerId() == null && !e.getArchived())
                        .map(Exercise::getMuscleGroup)
                        .distinct()
                        .sorted()
                        .collect(Collectors.toList());
        logger.info(
                "[GET /api/machines/muscle-groups] Returned {} muscle groups", muscleGroups.size());
        return muscleGroups;
    }

    // ✅ Get exercises by muscle group
    @GetMapping("/exercises/muscle/{muscleGroup}")
    public List<MachineExerciseResponse> getExercisesByMuscleGroup(@PathVariable String muscleGroup) {
        logger.info(
                "[GET /api/machines/exercises/muscle/{}] Fetching exercises for muscle group: {}",
                muscleGroup,
                muscleGroup);
        List<Exercise> exercises =
                exerciseRepository.findAll().stream()
                        .filter(
                                e ->
                                        e.getOwnerId() == null
                                                && !e.getArchived()
                                                && e.getMuscleGroup().equalsIgnoreCase(muscleGroup))
                        .collect(Collectors.toList());
        logger.info(
                "[GET /api/machines/exercises/muscle/{}] Returned {} exercises",
                muscleGroup,
                exercises.size());
        return withDemos(exercises);
    }

    // ✅ Get exercises for a specific equipment by ID
    @GetMapping("/{id}/exercises")
    public List<MachineExerciseResponse> getExercisesByEquipmentId(@PathVariable Long id) {
        logger.info(
                "[GET /api/machines/{}/exercises] Fetching exercises for equipment ID: {}", id, id);
        Optional<Equipment> equipment = equipmentRepository.findById(id);
        Equipment eq =
                equipment.orElseThrow(
                        () -> {
                            logger.error(
                                    "[GET /api/machines/{}/exercises] Equipment not found with ID:"
                                            + " {}",
                                    id,
                                    id);
                            return new RuntimeException("Equipment not found with ID: " + id);
                        });
        gymAccess.require(eq.getGymId());
        List<Exercise> exercises = new java.util.ArrayList<>(eq.getExercises());
        logger.info("[GET /api/machines/{}/exercises] Returned {} exercises", id, exercises.size());
        return withDemos(exercises);
    }

    private List<MachineExerciseResponse> withDemos(Collection<Exercise> exercises) {
        Map<Long, ExerciseDemo> found = demos.forExercises(exercises);
        return exercises.stream()
                .map(e -> MachineExerciseResponse.from(e, found.get(e.getId())))
                .toList();
    }

    // ✅ Get exercises for a specific equipment by code
    @GetMapping("/code/{code}/exercises")
    public List<MachineExerciseResponse> getExercisesByEquipmentCode(@PathVariable String code) {
        logger.info(
                "[GET /api/machines/code/{}/exercises] Fetching exercises for equipment code: {}",
                code,
                code);
        Optional<Equipment> equipment = equipmentRepository.findByCode(code);
        Equipment eq =
                equipment.orElseThrow(
                        () -> {
                            logger.error(
                                    "[GET /api/machines/code/{}/exercises] Equipment not found with"
                                            + " code: {}",
                                    code,
                                    code);
                            return new RuntimeException("Equipment not found with code: " + code);
                        });
        gymAccess.require(eq.getGymId());
        List<Exercise> exercises = new java.util.ArrayList<>(eq.getExercises());
        logger.info(
                "[GET /api/machines/code/{}/exercises] Returned {} exercises",
                code,
                exercises.size());
        return withDemos(exercises);
    }

    // ✅ Get machines by exercise (e.g., Bench Press)
    @GetMapping("/exercise/{exercise}")
    public List<MachineDTO> getMachinesByExercise(@PathVariable String exercise) {
        logger.info(
                "[GET /api/machines/exercise/{}] Fetching machines for exercise: {}",
                exercise,
                exercise);
        Predicate<Long> visible = gymAccess.visibleFilter();
        List<Equipment> equipment =
                equipmentRepository.findByExerciseName(exercise).stream()
                        .filter(e -> !e.isDeleted() && visible.test(e.getGymId()))
                        .toList();
        List<MachineDTO> dtos =
                equipment.stream().map(e -> toMachineDto(e, exercise)).collect(Collectors.toList());
        logger.info("[GET /api/machines/exercise/{}] Returned {} machines", exercise, dtos.size());
        return dtos;
    }

    // ✅ Get a machine by ID
    @GetMapping("/{id}")
    public MachineDTO getMachineById(@PathVariable @NonNull Long id) {
        logger.info("[GET /api/machines/{}] Fetching machine by ID: {}", id, id);
        Optional<Equipment> equipment = equipmentRepository.findById(id);
        Equipment eq =
                equipment.orElseThrow(
                        () -> {
                            logger.error(
                                    "[GET /api/machines/{}] Machine not found with ID: {}", id, id);
                            return new RuntimeException("Machine not found with ID: " + id);
                        });
        gymAccess.require(eq.getGymId());
        MachineDTO dto = toMachineDto(eq);
        logger.info(
                "[GET /api/machines/{}] Returned machine: {} ({})",
                id,
                dto.getName(),
                dto.getStatus());
        return dto;
    }

    /**
     * GET /api/machines/{id}/photo?v=… — the picture staff gave the machine. Open to everyone, since
     * image loaders don't send the sign-in header; the version makes it safe to cache for good.
     */
    @GetMapping("/{id:[0-9]+}/photo")
    public ResponseEntity<byte[]> getPhoto(@PathVariable Long id) {
        byte[] jpeg = photos.read(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(jpeg);
    }

    // ✅ Update machine status (accept JSON body)
    @PutMapping("/{id}/status")
    public MachineDTO updateMachineStatus(
            @PathVariable @NonNull Long id, @RequestBody Map<String, String> body) {
        logger.info("[PUT /api/machines/{}/status] Updating machine status for ID: {}", id, id);
        Equipment equipment =
                equipmentRepository
                        .findById(id)
                        .orElseThrow(
                                () -> {
                                    logger.error(
                                            "[PUT /api/machines/{}/status] Machine not found with"
                                                    + " ID: {}",
                                            id,
                                            id);
                                    return new RuntimeException("Machine not found with ID: " + id);
                                });

        gymAccess.require(equipment.getGymId());
        String status = body.get("status");
        if (status == null || status.isBlank()) {
            logger.error("[PUT /api/machines/{}/status] Missing 'status' in request body", id);
            throw new RuntimeException("Missing 'status' in request body");
        }
        status = statusToApply(equipment, status);

        String oldStatus = equipment.getStatus();
        equipment.setStatus(status);
        Equipment updated = equipmentRepository.save(equipment);
        logger.info(
                "[PUT /api/machines/{}/status] Updated machine {} from '{}' to '{}'",
                id,
                equipment.getName(),
                oldStatus,
                status);

        MachineDTO dto = toMachineDto(updated);

        // Broadcast update to all WebSocket clients
        messagingTemplate.convertAndSend("/topic/machines", dto);
        messagingTemplate.convertAndSend("/topic/gyms/" + updated.getGymId() + "/machines", dto);
        logger.info("[WebSocket] Broadcasted machine update for ID: {}", id);

        String username =
                SecurityContextHolder.getContext().getAuthentication() != null
                        ? SecurityContextHolder.getContext().getAuthentication().getName()
                        : "anonymous";
        String eventType = "In Use".equalsIgnoreCase(status) ? "CHECK_IN" : "CHECK_OUT";
        activityLogService.log(
                eventType,
                username,
                eventType + " on " + equipment.getName() + " (status: " + status + ")",
                equipment.getName());

        return dto;
    }

    // ✅ Get machine by code
    @GetMapping("/code/{code}")
    public MachineDTO getMachineByCode(@PathVariable @NonNull String code) {
        logger.info("[GET /api/machines/code/{}] Fetching machine by code: {}", code, code);
        Optional<Equipment> equipment = equipmentRepository.findByCode(code);
        Equipment eq =
                equipment.orElseThrow(
                        () -> {
                            logger.error(
                                    "[GET /api/machines/code/{}] Machine not found with code: {}",
                                    code,
                                    code);
                            return new RuntimeException("Machine not found with code: " + code);
                        });
        gymAccess.require(eq.getGymId());
        MachineDTO dto = toMachineDto(eq);
        logger.info(
                "[GET /api/machines/code/{}] Returned machine: {} ({})",
                code,
                dto.getName(),
                dto.getStatus());
        return dto;
    }

    // ✅ Update machine status by code
    @PutMapping("/code/{code}/status")
    public MachineDTO updateMachineStatusByCode(
            @PathVariable @NonNull String code, @RequestBody Map<String, String> body) {
        logger.info(
                "[PUT /api/machines/code/{}/status] Updating machine status for code: {}",
                code,
                code);
        Equipment equipment =
                equipmentRepository
                        .findByCode(code)
                        .orElseThrow(
                                () -> {
                                    logger.error(
                                            "[PUT /api/machines/code/{}/status] Machine not found"
                                                    + " with code: {}",
                                            code,
                                            code);
                                    return new RuntimeException(
                                            "Machine not found with code: " + code);
                                });

        gymAccess.require(equipment.getGymId());
        String status = body.get("status");
        if (status == null || status.isBlank()) {
            logger.error(
                    "[PUT /api/machines/code/{}/status] Missing 'status' in request body", code);
            throw new RuntimeException("Missing 'status' in request body");
        }
        status = statusToApply(equipment, status);

        String oldStatus = equipment.getStatus();
        equipment.setStatus(status);
        Equipment updated = equipmentRepository.save(equipment);
        logger.info(
                "[PUT /api/machines/code/{}/status] Updated machine {} from '{}' to '{}'",
                code,
                equipment.getName(),
                oldStatus,
                status);

        MachineDTO dto = toMachineDto(updated);

        // Broadcast update to all WebSocket clients
        messagingTemplate.convertAndSend("/topic/machines", dto);
        messagingTemplate.convertAndSend("/topic/gyms/" + updated.getGymId() + "/machines", dto);
        logger.info("[WebSocket] Broadcasted machine update for code: {}", code);

        String username =
                SecurityContextHolder.getContext().getAuthentication() != null
                        ? SecurityContextHolder.getContext().getAuthentication().getName()
                        : "anonymous";
        String eventType = "In Use".equalsIgnoreCase(status) ? "CHECK_IN" : "CHECK_OUT";
        activityLogService.log(
                eventType,
                username,
                eventType + " on " + equipment.getName() + " (status: " + status + ")",
                equipment.getName());

        return dto;
    }

    /**
     * Out-of-order machines are controlled by admins: members can't mark a machine out of order
     * (403) or check in to one (409). Checking out still succeeds, so a workout that was already in
     * progress can end, but the machine stays out of order.
     */
    private String statusToApply(Equipment equipment, String requested) {
        if (com.ureclive.urec_live_backend.entity.EquipmentStatuses.isOutOfOrder(requested)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    "Only admins can mark machines out of order");
        }
        if (!com.ureclive.urec_live_backend.entity.EquipmentStatuses.isOutOfOrder(
                equipment.getStatus())) {
            return requested;
        }
        if (com.ureclive.urec_live_backend.entity.EquipmentStatuses.IN_USE.equalsIgnoreCase(
                requested.trim())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "Machine is out of order");
        }
        return equipment.getStatus();
    }

    // ✅ Get all floor plans with equipment grouped by floor
    @GetMapping("/floor-plans")
    public List<FloorPlanResponse> getFloorPlans() {
        logger.info("[GET /api/machines/floor-plans] Fetching all floor plans with equipment");
        Predicate<Long> visible = gymAccess.visibleFilter();
        List<FloorPlan> plans =
                floorPlanRepository.findAllByActiveTrueOrderByFloorNumberAsc().stream()
                        .filter(f -> visible.test(f.getGymId()))
                        .toList();

        List<Equipment> inventory = equipmentRepository.findAllByDeletedFalse().stream()
                .filter(e -> visible.test(e.getGymId()))
                .toList();
        List<MachineDTO> copies = placements.copies(plans, inventory, this::toMachineDto);
        var placedTypes = copies.stream().map(MachineDTO::getTypeId).collect(Collectors.toSet());
        List<MachineDTO> unmapped = inventory.stream()
                .filter(e -> !placedTypes.contains(e.getId()))
                .map(this::toMachineDto)
                .toList();

        List<FloorPlanResponse> results = plans.stream()
                .map(plan -> FloorPlanResponse.from(plan, copies.stream()
                        .filter(d -> plan.getId().equals(d.getFloorPlanId()))
                        .toList()))
                .collect(Collectors.toCollection(java.util.ArrayList::new));

        if (plans.isEmpty() || !unmapped.isEmpty()) {
            FloorPlan inventoryPlan = new FloorPlan();
            inventoryPlan.setId(0L);
            inventoryPlan.setName(plans.isEmpty() ? "Gym Floor" : "Unmapped Equipment");
            inventoryPlan.setWidth(800);
            inventoryPlan.setHeight(600);
            inventoryPlan.setFloorNumber(1);
            inventoryPlan.setActive(true);
            results.add(FloorPlanResponse.from(inventoryPlan, unmapped));
        }
        return results;
    }

    // Backward-compatible single floor plan endpoint
    @GetMapping("/floor-plan")
    public org.springframework.http.ResponseEntity<FloorPlanResponse> getFloorPlan() {
        logger.info("[GET /api/machines/floor-plan] Fetching primary floor plan");
        List<FloorPlanResponse> plans = getFloorPlans();
        return org.springframework.http.ResponseEntity.ok(plans.get(0));
    }

    // Helper method to get primary exercise name
    private String getPrimaryExerciseName(Equipment equipment) {
        return equipment.getExercises().stream()
                .findFirst()
                .map(Exercise::getName)
                .orElse("Unknown");
    }

    private MachineDTO toMachineDto(Equipment equipment) {
        MachineDTO dto = new MachineDTO(equipment, getPrimaryExerciseName(equipment));
        return cvAvailabilityService.applySecondaryStatus(dto);
    }

    private MachineDTO toMachineDto(Equipment equipment, String exerciseName) {
        MachineDTO dto = new MachineDTO(equipment, exerciseName);
        return cvAvailabilityService.applySecondaryStatus(dto);
    }
}
