package com.ureclive.urec_live_backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ureclive.urec_live_backend.dto.MachineDTO;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.FloorPlanRepository;
import com.ureclive.urec_live_backend.service.LocalLayoutStore.Spot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocalLayoutStoreTest {
    @TempDir Path dir;
    final ObjectMapper mapper = new ObjectMapper();

    List<String> keys(LocalLayoutStore store) {
        return store.read().stream().map(s -> s.level() + ":" + s.key()).toList();
    }

    @Test void replaceLevelSwapsOneLevelsCopiesAndKeepsTheFileSorted() {
        var store = new LocalLayoutStore(dir.resolve("layout.json").toString(), mapper, null);
        assertTrue(store.read().isEmpty());

        store.replaceLevel(4, List.of(new Spot("B", 1, "Bike", 4, 1, 2), new Spot("A", 2, "Rower", 4, 3, 4), new Spot("A", 1, "Rower", 4, 5, 6)));
        assertEquals(List.of("4:A#1", "4:A#2", "4:B#1"), keys(store));

        store.replaceLevel(1, List.of(new Spot("C", 1, "Rack", 1, 7, 8)));
        assertEquals(List.of("1:C#1", "4:A#1", "4:A#2", "4:B#1"), keys(store));

        store.replaceLevel(4, List.of(new Spot("A", 1, "Rower", 4, 9, 9))); // A#2 and B#1 removed
        assertEquals(List.of("1:C#1", "4:A#1"), keys(store));
        assertEquals(new Spot("A", 1, "Rower", 4, 9, 9), store.read().get(1));

        store.replaceLevel(5, List.of(new Spot("C", 1, "Rack", 5, 0, 0))); // a copy saved on another level moves
        assertEquals(List.of("4:A#1", "5:C#1"), keys(store));

        store.replaceLevel(4, List.of());
        assertEquals(List.of("5:C#1"), keys(store));
    }

    @Test void copiesAreNumberedNeutralAndOnTheirTypesBuildingFloor() {
        var floors = mock(FloorPlanRepository.class);
        when(floors.findAllByActiveTrueOrderByFloorNumberAsc()).thenReturn(List.of(
                floor(7L, 1L, 4, false), floor(8L, 1L, 5, true), floor(9L, 2L, 6, false)));
        var store = new LocalLayoutStore(dir.resolve("layout.json").toString(), mapper, floors);
        store.replaceLevel(4, List.of(new Spot("LC", 2, "Old name", 4, 30, 40), new Spot("LC", 1, "Old name", 4, 10, 20),
                new Spot("GONE", 1, "Deleted machine", 4, 0, 0)));
        store.replaceLevel(5, List.of(new Spot("LC", 3, "Old name", 5, 0, 0))); // level 5 is only a drawing
        store.replaceLevel(6, List.of(new Spot("LC", 4, "Old name", 6, 0, 0))); // level 6 belongs to another gym

        var curl = new Equipment();
        curl.setId(3L);
        curl.setCode("LC");
        curl.setName("Leg Curl 1");
        curl.setGymId(1L);
        List<MachineDTO> copies = store.copies(List.of(curl), e -> {
            var d = new MachineDTO();
            d.setId(e.getId());
            d.setCode(e.getCode());
            d.setName(e.getName());
            d.setStatus("In Use");
            d.setHeldByMe(true);
            return d;
        });

        assertEquals(List.of("Leg Curl 1 #1", "Leg Curl 1 #2"), copies.stream().map(MachineDTO::getName).toList());
        MachineDTO first = copies.get(0);
        assertEquals(-3001L, first.getId());
        assertEquals(LocalLayoutStore.copyId(3, 1), first.getId());
        assertEquals(3L, first.getTypeId());
        assertEquals(1, first.getCopy());
        assertEquals("LC", first.getCode());
        assertEquals(LocalLayoutStore.COPY_STATUS, first.getStatus());
        assertFalse(first.getHeldByMe());
        assertEquals(7L, first.getFloorPlanId());
        assertEquals(10, first.getFloorX());
        assertEquals(20, first.getFloorY());
    }

    static FloorPlan floor(long id, long gymId, int level, boolean illustrative) {
        var f = new FloorPlan();
        f.setId(id);
        f.setGymId(gymId);
        f.setFloorNumber(level);
        f.setIllustrative(illustrative);
        return f;
    }

    @Test void refusesToSaveWithoutTheVenueFolder() {
        var store = new LocalLayoutStore(dir.resolve("missing/layout.json").toString(), mapper, null);
        var e = assertThrows(ResponseStatusException.class, () -> store.replaceLevel(1, List.of()));
        assertEquals(409, e.getStatusCode().value());
    }

    @Test void onlyTheWordLocalSwitchesItOn() {
        assertTrue(LocalLayoutStore.requested("local"));
        assertTrue(LocalLayoutStore.requested("LOCAL"));
        assertFalse(LocalLayoutStore.requested(null));
        assertFalse(LocalLayoutStore.requested("cloud"));
    }
}
