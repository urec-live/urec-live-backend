package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.DaySessionStatus;
import com.ureclive.urec_live_backend.entity.WorkoutDaySession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface WorkoutDaySessionRepository extends JpaRepository<WorkoutDaySession, Long> {
    Optional<WorkoutDaySession> findByUserIdAndClientId(Long userId, String clientId);

    Optional<WorkoutDaySession> findByUserIdAndWorkoutDate(Long userId, LocalDate workoutDate);

    List<WorkoutDaySession> findByUserIdAndWorkoutDateBetweenOrderByWorkoutDate(
            Long userId, LocalDate from, LocalDate to);

    /** The member's live workouts: status LIVE and still inside the 12-hour window. */
    List<WorkoutDaySession> findByUserIdAndStatusAndFinishByAfter(
            Long userId, DaySessionStatus status, Instant now);

    /** The session count: one per workout started, minus the ones reset (their rows are deleted). */
    long countByUserId(Long userId);
}
