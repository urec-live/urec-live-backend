package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.entity.WorkoutPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WorkoutPlanRepository extends JpaRepository<WorkoutPlan, Long> {

    Optional<WorkoutPlan> findByUserAndActiveTrue(User user);

    Optional<WorkoutPlan> findByUserAndGuestImportId(User user, String guestImportId);

    List<WorkoutPlan> findByUser(User user);

    List<WorkoutPlan> findByUserAndVisibility(User user, WorkoutPlan.PlanVisibility visibility);
}
