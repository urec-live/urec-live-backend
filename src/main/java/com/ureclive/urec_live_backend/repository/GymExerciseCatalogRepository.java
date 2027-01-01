package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.GymExerciseCatalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface GymExerciseCatalogRepository
        extends JpaRepository<GymExerciseCatalog, GymExerciseCatalog.Key> {
    List<GymExerciseCatalog> findAllByGymId(Long gymId);

    Optional<GymExerciseCatalog> findByGymIdAndExerciseId(Long gymId, Long exerciseId);

    interface ExerciseKey {
        Long getExerciseId();

        String getExerciseKey();
    }

    /** The catalog keys these exercises have at the gym, without loading their details. */
    @Query("""
            select c.exerciseId as exerciseId, c.exerciseKey as exerciseKey
            from GymExerciseCatalog c, Gym g
            where g.id = c.gymId and g.name = :gymName and g.active = true and c.exerciseId in :exerciseIds
            """)
    List<ExerciseKey> findKeys(String gymName, Collection<Long> exerciseIds);
}
