package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.PlanSwitch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface PlanSwitchRepository extends JpaRepository<PlanSwitch, Long> {

    /** A member's switches from {@code since} on, oldest first. */
    List<PlanSwitch> findByUserIdAndSwitchedAtGreaterThanEqualOrderBySwitchedAtAscIdAsc(Long userId, Instant since);
}
