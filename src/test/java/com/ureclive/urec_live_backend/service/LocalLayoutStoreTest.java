package com.ureclive.urec_live_backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.service.LocalLayoutStore.Spot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LocalLayoutStoreTest {
    @TempDir Path dir;
    final ObjectMapper mapper = new ObjectMapper();

    @Test void savesUpsertRemoveAndSortByLevelThenCode() {
        var store = new LocalLayoutStore(dir.resolve("layout.json").toString(), mapper, null);
        assertTrue(store.read().isEmpty());

        store.save(List.of(new Spot("B", "Bike", 4, 1, 2), new Spot("A", "Rower", 4, 3, 4), new Spot("C", "Rack", 1, 5, 6)), List.of());
        store.save(List.of(new Spot("A", "Rower", 5, 7, 8)), List.of("C"));

        assertEquals(List.of("B", "A"), List.copyOf(store.read().keySet()));
        assertEquals(new Spot("A", "Rower", 5, 7, 8), store.read().get("A"));
    }

    @Test void refusesToSaveWithoutTheVenueFolder() {
        var store = new LocalLayoutStore(dir.resolve("missing/layout.json").toString(), mapper, null);
        var e = assertThrows(ResponseStatusException.class, () -> store.save(List.of(), List.of()));
        assertEquals(409, e.getStatusCode().value());
    }

    @Test void onlyTheWordLocalSwitchesItOn() {
        assertTrue(LocalLayoutStore.requested("local"));
        assertTrue(LocalLayoutStore.requested("LOCAL"));
        assertFalse(LocalLayoutStore.requested(null));
        assertFalse(LocalLayoutStore.requested("cloud"));
    }
}
