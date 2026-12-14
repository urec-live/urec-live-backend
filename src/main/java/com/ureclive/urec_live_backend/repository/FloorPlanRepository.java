package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.FloorPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FloorPlanRepository extends JpaRepository<FloorPlan, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<FloorPlan> findLockedByIdAndActiveTrue(Long id);

    Optional<FloorPlan> findByActiveTrue();

    List<FloorPlan> findAllByActiveTrueOrderByFloorNumberAsc();

    Optional<FloorPlan> findByIdAndActiveTrue(Long id);
}
