package com.ureclive.urec_live_backend.repository;

import com.ureclive.urec_live_backend.entity.GymExerciseCatalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GymExerciseCatalogRepository
        extends JpaRepository<GymExerciseCatalog, GymExerciseCatalog.Key> {
    List<GymExerciseCatalog> findAllByGymId(Long gymId);

    Optional<GymExerciseCatalog> findByGymIdAndExerciseId(Long gymId, Long exerciseId);
}
