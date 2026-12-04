package com.ureclive.urec_live_backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.dto.MachineDTO;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.FloorPlanRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.function.Function;

/**
 * A sandbox for machine positions: a JSON file in the backend repo (venue/equipment-locations.json),
 * read and written instead of the database by requests with "X-Map-Layout: local" (the admin Floor
 * Map's Local switch, the app's dev-only Local map layout switch). Machines are keyed by code and
 * placed by level (the floorNumber of a non-illustrative floor), so the file works on any database.
 * Outside the repo (prod) the file is missing: everything reads as unplaced and saves fail with 409.
 */
@Service
public class LocalLayoutStore {
    public static final String HEADER = "X-Map-Layout";

    public record Spot(String code, String name, int level, double x, double y) {}

    record Layout(int pxPerMetre, List<Spot> machines) {}

    private final Path file;
    private final ObjectMapper mapper;
    private final FloorPlanRepository floorPlans;

    public LocalLayoutStore(
            @Value("${urec.map.local-layout-file:venue/equipment-locations.json}") String file,
            ObjectMapper mapper,
            FloorPlanRepository floorPlans) {
        this.file = Path.of(file);
        this.mapper = mapper;
        this.floorPlans = floorPlans;
    }

    public static boolean requested(String header) {
        return "local".equalsIgnoreCase(header);
    }

    /** Spots by machine code; empty when there's no file. */
    public synchronized Map<String, Spot> read() {
        if (!Files.exists(file)) return Map.of();
        try {
            Map<String, Spot> spots = new LinkedHashMap<>();
            for (Spot s : mapper.readValue(file.toFile(), Layout.class).machines()) spots.put(s.code(), s);
            return spots;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Couldn't read " + file, e);
        }
    }

    /** Adds or moves the given spots and removes the given codes, keeping the file sorted by level, then code. */
    public synchronized void save(Collection<Spot> spots, Collection<String> removedCodes) {
        Path dir = file.toAbsolutePath().getParent();
        if (!Files.isDirectory(dir))
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The local layout needs " + dir + " (run the backend from urec-live-backend)");
        Map<String, Spot> all = new HashMap<>(read());
        removedCodes.forEach(all::remove);
        spots.forEach(s -> all.put(s.code(), s));
        List<Spot> sorted = all.values().stream()
                .sorted(Comparator.comparingInt(Spot::level).thenComparing(Spot::code))
                .toList();
        try {
            Path tmp = Files.createTempFile(dir, "equipment-locations", ".tmp");
            mapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), new Layout(20, sorted));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Couldn't write " + file, e);
        }
    }

    /** The machines as DTOs with their positions from the file; machines it doesn't list are unplaced. */
    public List<MachineDTO> toDtos(List<Equipment> machines, Function<Equipment, MachineDTO> toDto) {
        Map<String, Spot> spots = read();
        List<FloorPlan> floors = floorPlans.findAllByActiveTrueOrderByFloorNumberAsc().stream()
                .filter(f -> !f.isIllustrative())
                .sorted(Comparator.comparing(FloorPlan::getId))
                .toList();
        return machines.stream().map(e -> {
            MachineDTO dto = toDto.apply(e);
            Spot s = spots.get(e.getCode());
            FloorPlan plan = s == null ? null : floors.stream()
                    .filter(f -> Objects.equals(f.getGymId(), e.getGymId()) && Objects.equals(f.getFloorNumber(), s.level()))
                    .findFirst().orElse(null);
            dto.setFloorPlanId(plan == null ? null : plan.getId());
            dto.setFloorX(plan == null ? null : s.x());
            dto.setFloorY(plan == null ? null : s.y());
            return dto;
        }).toList();
    }
}
