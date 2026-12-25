package com.ureclive.urec_live_backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.dto.FloorLayout;
import com.ureclive.urec_live_backend.service.FloorLayoutValidator;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** The building's drawing in venue/urec-floors.json, and the migration that brings it to databases that have the floors already. */
class VenueFloorsTest {
    private static final ObjectMapper mapper = new ObjectMapper();

    private static JsonNode floors() throws Exception {
        try (var in = VenueFloorsTest.class.getResourceAsStream("/venue/urec-floors.json")) {
            return mapper.readTree(in);
        }
    }

    private static Map<String, FloorLayout.Area> areas(String floor) throws Exception {
        var areas = new HashMap<String, FloorLayout.Area>();
        for (var f : floors())
            if (f.get("name").asText().equals(floor))
                for (var a : mapper.treeToValue(f.get("layout"), FloorLayout.class).areas()) areas.put(a.id(), a);
        return areas;
    }

    @Test
    void everyFloorPassesTheValidator() throws Exception {
        var validator = new FloorLayoutValidator();
        int checked = 0;
        for (var f : floors()) {
            validator.validate(mapper.treeToValue(f.get("layout"), FloorLayout.class), f.get("width").asInt(), f.get("height").asInt());
            checked++;
        }
        assertEquals(5, checked);
    }

    @Test
    void theMigrationGivesTheSameDrawingAsANewDatabase() throws Exception {
        var sql = Files.readString(Path.of("migrations/20261225_level_4_track_level_5_restroom.sql"));
        var rows = Pattern.compile("\\('(Level \\d)', '(l\\d-[a-z0-9-]+)',\\s*'(\\[[^']*])'::jsonb,\\s*'(\\[[^']*])'::jsonb\\)").matcher(sql);
        var moved = new HashSet<String>();
        while (rows.find()) {
            String floor = rows.group(1), id = rows.group(2);
            JsonNode was = mapper.readTree(rows.group(3)), goes = mapper.readTree(rows.group(4));
            assertNotEquals(was, goes, id + " doesn't move");
            assertEquals(mapper.valueToTree(areas(floor).get(id).points()), goes, id);
            moved.add(id);
        }
        assertEquals(Set.of("l4-track-3", "l4-fitness", "l4-void-2", "l4-void-3", "l4-stairs-3", "l5-restroom"), moved);
    }
}
