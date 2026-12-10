package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.EquipmentPlacement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface EquipmentPlacementRepository extends JpaRepository<EquipmentPlacement, Long> {

    List<EquipmentPlacement> findAllByFloorPlanIdIn(Collection<Long> floorPlanIds);

    List<EquipmentPlacement> findAllByEquipmentIdIn(Collection<Long> equipmentIds);

    /** A bulk delete runs at once; deleting entities would flush after the inserts that reuse their keys. */
    @Modifying
    @Query("DELETE FROM EquipmentPlacement p WHERE p.floorPlanId = :floorPlanId")
    void deleteByFloorPlanId(@Param("floorPlanId") Long floorPlanId);
}
