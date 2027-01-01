package com.ureclive.urec_live_backend.dto;

import com.ureclive.urec_live_backend.entity.Exercise;

/** An exercise as the machine endpoints list it: every field of the Exercise entity, plus its 3D demo (null without one). */
public record MachineExerciseResponse(
        Long id,
        String name,
        String muscleGroup,
        String secondaryMuscles,
        String equipmentType,
        String trainingType,
        String loggingMode,
        String instructions,
        String gifUrl,
        Long ownerId,
        boolean archived,
        ExerciseDemo demo) {

    public static MachineExerciseResponse from(Exercise e, ExerciseDemo demo) {
        return new MachineExerciseResponse(
                e.getId(),
                e.getName(),
                e.getMuscleGroup(),
                e.getSecondaryMuscles(),
                e.getEquipmentType(),
                e.getTrainingType(),
                e.getLoggingMode(),
                e.getInstructions(),
                e.getGifUrl(),
                e.getOwnerId(),
                e.getArchived(),
                demo);
    }
}
