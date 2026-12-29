package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.entity.WorkoutPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WorkoutPlanRepository extends JpaRepository<WorkoutPlan, Long> {

    Optional<WorkoutPlan> findByUserAndActiveTrue(User user);

    /** The member's splits as the Workout Splits page lists them: listed or current, oldest first. */
    @Query("select p from WorkoutPlan p where p.user = :user and (p.listed = true or p.active = true)"
            + " order by p.createdAt asc, p.id asc")
    List<WorkoutPlan> findSplits(@Param("user") User user);

    Optional<WorkoutPlan> findByUserAndGuestImportId(User user, String guestImportId);

    List<WorkoutPlan> findByUser(User user);

    List<WorkoutPlan> findByUserAndVisibility(User user, WorkoutPlan.PlanVisibility visibility);
}
