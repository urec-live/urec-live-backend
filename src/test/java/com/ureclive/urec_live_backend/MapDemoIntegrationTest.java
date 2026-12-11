package com.ureclive.urec_live_backend;
import com.ureclive.urec_live_backend.entity.EquipmentPlacement;
import com.ureclive.urec_live_backend.entity.FloorPlan;
import com.ureclive.urec_live_backend.repository.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:map-demo-only;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles({"test","map-demo"})
class MapDemoIntegrationTest {
    @Autowired MapDemoInitializer demo;
    @Autowired VenueFloorsInitializer venue;
    @Autowired FloorPlanRepository floors;
    @Autowired EquipmentRepository machines;
    @Autowired EquipmentPlacementRepository placements;
    @Test void createsTheBuildingFloorsAnd160UnplacedMachinesAndNeverOverwritesEdits() throws Exception {
        var created=floors.findAllByActiveTrueOrderByFloorNumberAsc();
        assertEquals(List.of(1,2,3,4,5),created.stream().map(FloorPlan::getFloorNumber).toList());
        assertEquals(List.of("Level 1","Level 2","Level 3","Level 4","Level 5"),created.stream().map(FloorPlan::getName).toList());
        assertTrue(created.stream().noneMatch(FloorPlan::isIllustrative));
        assertEquals(List.of(1820,2480,2680,2680,2680),created.stream().map(FloorPlan::getWidth).toList());
        assertTrue(created.stream().allMatch(f->f.getLayout().areas().size()>10));
        assertEquals(160,machines.count());
        assertTrue(machines.findAll().stream().allMatch(m->m.getFloorPlan()==null&&m.getFloorX()==null));
        // Staff place a machine, rename a floor and take a machine out of order; restarts keep all of it.
        var floor=created.getFirst();floor.setName("Staff edited name");floors.save(floor);
        var machine=machines.findAll().getFirst();machine.setStatus("Out of Order");machines.save(machine);placements.save(new EquipmentPlacement(machine.getId(),1,floor.getId(),1000,400,null));
        venue.run(new DefaultApplicationArguments());demo.run(new DefaultApplicationArguments());
        assertEquals(5,floors.count());assertEquals(160,machines.count());
        assertEquals("Staff edited name",floors.findById(floor.getId()).orElseThrow().getName());
        var after=machines.findById(machine.getId()).orElseThrow();
        assertEquals("Out of Order",after.getStatus());assertEquals(List.of(1000.0),placements.findAllByFloorPlanIdIn(List.of(floor.getId())).stream().map(EquipmentPlacement::getFloorX).toList());
        // A floor an admin deleted stays deleted.
        floor.setActive(false);floors.save(floor);
        venue.run(new DefaultApplicationArguments());
        assertEquals(5,floors.count());
        // A database seeded before Level 2 was traced gets just that level on the next start.
        floors.delete(floors.findAll().stream().filter(f->f.getFloorNumber()==2).findFirst().orElseThrow());
        venue.run(new DefaultApplicationArguments());
        assertEquals(5,floors.count());
        assertEquals("Level 2",floors.findAll().stream().filter(f->f.getFloorNumber()==2).findFirst().orElseThrow().getName());
        assertFalse(floors.findById(floor.getId()).orElseThrow().getActive());
    }
}
