package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.dto.FloorPlanResponse;
import com.ureclive.urec_live_backend.dto.MachineDTO;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.Exercise;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.EquipmentRepository;
import com.ureclive.urec_live_backend.repository.FloorPlanRepository;
import com.ureclive.urec_live_backend.entity.EquipmentPlacement;
import com.ureclive.urec_live_backend.service.EquipmentPlacements;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/floor-plans")
@CrossOrigin(origins = "*")
@PreAuthorize("hasAuthority('ADMIN') or hasAuthority('ROLE_ADMIN')")
public class AdminFloorPlanController {
    @Autowired private com.ureclive.urec_live_backend.service.FloorLayoutValidator layoutValidator;
    @Autowired private com.ureclive.urec_live_backend.service.UrecAdminScope facility;
    @Autowired private EquipmentPlacements placements;

    @org.springframework.beans.factory.annotation.Autowired
    private com.ureclive.urec_live_backend.repository.GymRepository gymRepository;

    private static final Logger logger = LoggerFactory.getLogger(AdminFloorPlanController.class);

    private final FloorPlanRepository floorPlanRepository;
    private final EquipmentRepository equipmentRepository;

    @Autowired
    public AdminFloorPlanController(
            FloorPlanRepository floorPlanRepository, EquipmentRepository equipmentRepository) {
        this.floorPlanRepository = floorPlanRepository;
        this.equipmentRepository = equipmentRepository;
    }

    @GetMapping
    public List<FloorPlanResponse> getAll() {
        logger.info("[GET /api/admin/floor-plans] Fetching all floor plans");
        return withCopies(floorPlanRepository.findAllByActiveTrueOrderByFloorNumberAsc().stream()
                .filter(f -> facility.includes(f.getGymId()))
                .toList());
    }

    @PutMapping("/{id}/layout")
    @org.springframework.transaction.annotation.Transactional
    public FloorPlanResponse updateLayout(@PathVariable Long id,
            @RequestBody com.ureclive.urec_live_backend.dto.FloorLayout layout) {
        FloorPlan plan = floorPlanRepository.findByIdAndActiveTrue(id)
                .filter(f -> facility.includes(f.getGymId()))
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND));
        layoutValidator.validate(layout, plan.getWidth(), plan.getHeight());
        plan.setLayout(layout);
        floorPlanRepository.save(plan);
        return withCopies(plan);
    }

    /** The catalog the Floor Map places copies from: every machine, however many copies are placed. */
    @GetMapping("/unassigned-equipment")
    public List<MachineDTO> getUnassignedEquipment() {
        logger.info("[GET /api/admin/floor-plans/unassigned-equipment] Fetching the equipment catalog");
        return facilityMachines().stream().map(e -> new MachineDTO(e, getPrimaryExerciseName(e))).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FloorPlanResponse create(@RequestBody Map<String, Object> body) {
        String name = (String) body.get("name");
        Integer width = body.containsKey("width") ? ((Number) body.get("width")).intValue() : 800;
        Integer height =
                body.containsKey("height") ? ((Number) body.get("height")).intValue() : 600;
        Integer floorNumber =
                body.containsKey("floorNumber") ? ((Number) body.get("floorNumber")).intValue() : 1;

        logger.info(
                "[POST /api/admin/floor-plans] Creating floor plan: {} (floor {})",
                name,
                floorNumber);

        FloorPlan plan = new FloorPlan();
        plan.setGymId(gymRepository.findByName("UREC").orElseThrow().getId());
        plan.setName(name);
        plan.setWidth(width);
        plan.setHeight(height);
        plan.setFloorNumber(floorNumber);
        plan.setActive(true);

        layoutValidator.validate(plan.getLayout(), width, height);
        FloorPlan saved = floorPlanRepository.save(plan);
        return FloorPlanResponse.from(saved, List.of());
    }

    @PutMapping("/{id}")
    @org.springframework.transaction.annotation.Transactional
    public FloorPlanResponse update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        logger.info("[PUT /api/admin/floor-plans/{}] Updating floor plan", id);
        FloorPlan plan =
                floorPlanRepository
                        .findById(id)
                        .filter(f -> facility.includes(f.getGymId()))
                        .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Floor plan not found"));

        if (body.containsKey("name")) plan.setName((String) body.get("name"));
        if (body.containsKey("width")) plan.setWidth(((Number) body.get("width")).intValue());
        if (body.containsKey("height")) plan.setHeight(((Number) body.get("height")).intValue());
        if (body.containsKey("floorNumber"))
            plan.setFloorNumber(((Number) body.get("floorNumber")).intValue());

        layoutValidator.validate(plan.getLayout(), plan.getWidth(), plan.getHeight());
        for (EquipmentPlacement copy : placements.onFloor(id))
            layoutValidator.point(copy.getFloorX(), copy.getFloorY(), plan.getWidth(), plan.getHeight());
        return withCopies(floorPlanRepository.save(plan));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @org.springframework.transaction.annotation.Transactional
    public void delete(@PathVariable Long id) {
        logger.info("[DELETE /api/admin/floor-plans/{}] Soft-deleting floor plan", id);
        FloorPlan plan =
                floorPlanRepository
                        .findById(id)
                        .filter(f -> facility.includes(f.getGymId()))
                        .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Floor plan not found"));
        plan.setActive(false);

        placements.clearFloor(id);
        // Machine rows placed before copies existed
        List<Equipment> equipment = equipmentRepository.findAllByDeletedFalseAndFloorPlanId(id);
        for (Equipment e : equipment) {
            e.setFloorPlan(null);
            e.setFloorX(null);
            e.setFloorY(null);
        }
        equipmentRepository.saveAll(equipment);
        floorPlanRepository.save(plan);
    }

    /** One copy of machine {@code equipmentId}: its number (1–999, unique per machine across floors), spot and marker width (null: the default). */
    public record EquipmentMapPosition(Long equipmentId, Double floorX, Double floorY, Integer copy, Integer floorSize) {}

    /** Saves a floor's whole list of copies, so an empty list clears it. */
    @PutMapping("/{id}/equipment")
    @org.springframework.transaction.annotation.Transactional
    public FloorPlanResponse updateEquipmentPositions(
            @PathVariable Long id, @RequestBody List<EquipmentMapPosition> positions) {
        logger.info(
                "[PUT /api/admin/floor-plans/{}/equipment] Saving {} copies",
                id,
                positions.size());
        FloorPlan plan =
                floorPlanRepository
                        .findLockedByIdAndActiveTrue(id)
                        .filter(f -> facility.includes(f.getGymId()))
                        .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Floor plan not found"));

        layoutValidator.check(positions.size() <= 1000, "At most 1000 positions");
        List<EquipmentPlacement> copies = new java.util.ArrayList<>();
        Map<Long, String> names = new java.util.HashMap<>();
        java.util.Set<String> keys = new java.util.HashSet<>();
        Map<String,String> tags = new java.util.HashMap<>();
        for (var old : placements.onFloor(id))
            tags.put(old.getEquipmentId() + "#" + old.getCopyNumber(), old.getAssetTag());
        for (EquipmentMapPosition pos : positions) {
            layoutValidator.check(pos != null && pos.equipmentId() != null, "Equipment ID is required");
            Equipment equipment =
                    equipmentRepository
                            .findById(pos.equipmentId())
                            .filter(e -> facility.includes(e.getGymId()))
                            .orElseThrow(
                                    () ->
                                            new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Equipment not found"));
            layoutValidator.check(java.util.Objects.equals(equipment.getGymId(), plan.getGymId()) && !equipment.isDeleted() && Boolean.TRUE.equals(plan.getActive()), "Equipment and active floor must belong to the same gym");
            layoutValidator.point(pos.floorX(), pos.floorY(), plan.getWidth(), plan.getHeight());
            Integer copy = pos.copy();
            layoutValidator.check(copy != null && copy >= 1 && copy <= 999, "A copy number from 1 to 999 is required");
            layoutValidator.check(keys.add(equipment.getId() + "#" + copy), "Each copy can be placed only once");
            Integer size = pos.floorSize();
            layoutValidator.check(size == null || (size >= EquipmentPlacements.MIN_SIZE && size <= EquipmentPlacements.MAX_SIZE),
                    "Size must be from " + EquipmentPlacements.MIN_SIZE + " to " + EquipmentPlacements.MAX_SIZE);
            names.put(equipment.getId(), equipment.getName());
            var placed = new EquipmentPlacement(equipment.getId(), copy, plan.getId(), pos.floorX(), pos.floorY(), size);
            placed.setAssetTag(tags.get(equipment.getId() + "#" + copy));
            copies.add(placed);
        }
        placements.replaceFloor(plan, copies, names);
        return withCopies(plan);
    }

    /** Errors carry their reason, so the Floor Map can say what to fix (Spring's default body leaves it out). */
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> error(org.springframework.web.server.ResponseStatusException e) {
        return org.springframework.http.ResponseEntity.status(e.getStatusCode())
                .body(Map.of("status", e.getStatusCode().value(), "message", java.util.Objects.toString(e.getReason(), "")));
    }

    private List<Equipment> facilityMachines() {
        return equipmentRepository.findAllByDeletedFalse().stream()
                .filter(e -> facility.includes(e.getGymId()))
                .toList();
    }

    /** Each floor with its copies of this facility's machines. */
    private List<FloorPlanResponse> withCopies(List<FloorPlan> plans) {
        List<MachineDTO> copies = placements.copies(plans, facilityMachines(), e -> new MachineDTO(e, getPrimaryExerciseName(e)));
        return plans.stream()
                .map(plan -> FloorPlanResponse.from(plan, copies.stream()
                        .filter(d -> plan.getId().equals(d.getFloorPlanId()))
                        .toList()))
                .toList();
    }

    private FloorPlanResponse withCopies(FloorPlan plan) {
        return withCopies(List.of(plan)).getFirst();
    }

    private String getPrimaryExerciseName(Equipment equipment) {
        return equipment.getExercises().stream()
                .findFirst()
                .map(Exercise::getName)
                .orElse("Unknown");
    }
}
