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
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A sandbox map: a JSON file in the backend repo (venue/equipment-locations.json), read and written
 * instead of the database by requests with "X-Map-Layout: local" (the admin Floor Map's Local switch,
 * the app's dev-only Local map layout switch). Each database machine is a type there, and the file
 * holds any number of copies of it ("Leg Curl 1 #2"), keyed by the type's code and the copy number and
 * placed by level (the floorNumber of a non-illustrative floor), so the file works on any database.
 * Outside the repo (prod) the file is missing: nothing is placed and saves fail with 409.
 */
@Service
public class LocalLayoutStore {
    public static final String HEADER = "X-Map-Layout";
    /** Copies aren't database rows, so they have no live status. */
    public static final String COPY_STATUS = "No live status";

    public record Spot(String code, int copy, String name, int level, double x, double y) {
        public String key() { return code + "#" + copy; }
    }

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

    /** A copy's id in responses: negative, so it never matches a real machine, and the same on every read. */
    public static long copyId(long typeId, int copy) {
        return -(typeId * 1000 + copy);
    }

    /** The copies in the file; empty when there's no file. */
    public synchronized List<Spot> read() {
        if (!Files.exists(file)) return List.of();
        try {
            return mapper.readValue(file.toFile(), Layout.class).machines();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Couldn't read " + file, e);
        }
    }

    /**
     * Makes the given spots the level's copies: the level's other copies go, and a copy saved here
     * leaves any other level. Keeps the file sorted by level, code, then copy.
     */
    public synchronized void replaceLevel(int level, Collection<Spot> spots) {
        Path dir = file.toAbsolutePath().getParent();
        if (!Files.isDirectory(dir))
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The local layout needs " + dir + " (run the backend from urec-live-backend)");
        Set<String> saved = spots.stream().map(Spot::key).collect(Collectors.toSet());
        List<Spot> all = Stream.concat(
                        read().stream().filter(s -> s.level() != level && !saved.contains(s.key())),
                        spots.stream())
                .sorted(Comparator.comparingInt(Spot::level).thenComparing(Spot::code).thenComparingInt(Spot::copy))
                .toList();
        try {
            Path tmp = Files.createTempFile(dir, "equipment-locations", ".tmp");
            mapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), new Layout(20, all));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Couldn't write " + file, e);
        }
    }

    /**
     * One DTO per copy of these machine types, on its type's gym's floor at the copy's level. Copies of
     * other types, or on a level that gym has no building floor for, are left out.
     */
    public List<MachineDTO> copies(List<Equipment> types, Function<Equipment, MachineDTO> toDto) {
        Map<String, Equipment> byCode = new HashMap<>();
        types.stream().filter(e -> e.getCode() != null).forEach(e -> byCode.putIfAbsent(e.getCode(), e));
        List<FloorPlan> floors = floorPlans.findAllByActiveTrueOrderByFloorNumberAsc().stream()
                .filter(f -> !f.isIllustrative())
                .sorted(Comparator.comparing(FloorPlan::getId))
                .toList();
        return read().stream().flatMap(s -> {
            Equipment type = byCode.get(s.code());
            FloorPlan plan = type == null ? null : floors.stream()
                    .filter(f -> Objects.equals(f.getGymId(), type.getGymId()) && Objects.equals(f.getFloorNumber(), s.level()))
                    .findFirst().orElse(null);
            if (plan == null) return Stream.empty();
            MachineDTO dto = toDto.apply(type);
            dto.setId(copyId(type.getId(), s.copy()));
            dto.setTypeId(type.getId());
            dto.setCopy(s.copy());
            dto.setName(type.getName() + " #" + s.copy());
            dto.setStatus(COPY_STATUS);
            dto.setHeldByMe(false);
            dto.setFloorPlanId(plan.getId());
            dto.setFloorX(s.x());
            dto.setFloorY(s.y());
            return Stream.of(dto);
        }).toList();
    }
}
