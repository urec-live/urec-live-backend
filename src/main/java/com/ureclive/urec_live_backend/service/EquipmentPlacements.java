package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.dto.MachineDTO;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.EquipmentPlacement;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.EquipmentPlacementRepository;
import com.ureclive.urec_live_backend.repository.FloorPlanRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The machines on the floor maps. Each equipment row is a type, and the maps hold numbered copies of
 * it ("Leg Curl Machine 1 #2", table equipment_placements). The admin Floor Map saves a floor's whole
 * list of copies at once.
 */
@Service
public class EquipmentPlacements {
    /** Copies are spots on a map, not machines with a sensor or QR code, so they have no live status. */
    public static final String COPY_STATUS = "No live status";
    /** A copy's marker width in floor pixels (the admin's default is 40), from MIN_SIZE to MAX_SIZE. */
    public static final int MIN_SIZE = 20, MAX_SIZE = 160;

    private final EquipmentPlacementRepository placements;
    private final FloorPlanRepository floorPlans;

    public EquipmentPlacements(EquipmentPlacementRepository placements, FloorPlanRepository floorPlans) {
        this.placements = placements;
        this.floorPlans = floorPlans;
    }

    /** A copy's id in responses: negative, so it never matches a real machine, and the same on every read. */
    public static long copyId(long typeId, int copy) {
        return -(typeId * 1000 + copy);
    }

    /** One DTO per copy on these floors. Copies of machines not in {@code types} (deleted, another gym) are left out. */
    public List<MachineDTO> copies(Collection<FloorPlan> plans, List<Equipment> types, Function<Equipment, MachineDTO> toDto) {
        if (plans.isEmpty()) return List.of();
        Map<Long, Equipment> byId = types.stream().collect(Collectors.toMap(Equipment::getId, e -> e, (a, b) -> a));
        return placements.findAllByFloorPlanIdIn(plans.stream().map(FloorPlan::getId).toList()).stream()
                .filter(p -> byId.containsKey(p.getEquipmentId()))
                .sorted(Comparator.comparing(EquipmentPlacement::getEquipmentId).thenComparing(EquipmentPlacement::getCopyNumber))
                .map(p -> {
                    Equipment type = byId.get(p.getEquipmentId());
                    MachineDTO dto = toDto.apply(type);
                    dto.setId(copyId(type.getId(), p.getCopyNumber()));
                    dto.setTypeId(type.getId());
                    dto.setCopy(p.getCopyNumber());
                    dto.setName(type.getName() + " #" + p.getCopyNumber());
                    dto.setStatus(COPY_STATUS);
                    dto.setHeldByMe(false);
                    dto.setFloorPlanId(p.getFloorPlanId());
                    dto.setFloorX(p.getFloorX());
                    dto.setFloorY(p.getFloorY());
                    dto.setFloorSize(p.getFloorSize());
                    return dto;
                })
                .toList();
    }

    public List<EquipmentPlacement> onFloor(Long floorPlanId) {
        return placements.findAllByFloorPlanIdIn(List.of(floorPlanId));
    }

    /**
     * Makes {@code copies} the floor's whole list. A copy whose number its type already uses on another
     * floor is refused with 409, naming the machine ({@code names}: type id to name) and that floor.
     */
    @Transactional
    public void replaceFloor(FloorPlan plan, List<EquipmentPlacement> copies, Map<Long, String> names) {
        Set<String> keys = copies.stream().map(c -> c.getEquipmentId() + "#" + c.getCopyNumber()).collect(Collectors.toSet());
        if (!copies.isEmpty()) {
            for (EquipmentPlacement other : placements.findAllByEquipmentIdIn(names.keySet())) {
                if (other.getFloorPlanId().equals(plan.getId()) || !keys.contains(other.getEquipmentId() + "#" + other.getCopyNumber()))
                    continue;
                String floor = floorPlans.findById(other.getFloorPlanId()).map(FloorPlan::getName).orElse("another floor");
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        names.get(other.getEquipmentId()) + " #" + other.getCopyNumber() + " is already on " + floor);
            }
        }
        placements.deleteByFloorPlanId(plan.getId());
        placements.saveAll(copies);
    }

    @Transactional
    public void clearFloor(Long floorPlanId) {
        placements.deleteByFloorPlanId(floorPlanId);
    }
}
