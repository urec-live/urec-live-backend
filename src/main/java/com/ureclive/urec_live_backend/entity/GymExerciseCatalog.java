package com.ureclive.urec_live_backend.entity;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.io.Serializable;
import java.util.Objects;

/** Read-only mapping of metadata imported separately into the gym catalog. */
@Entity
@Immutable
@Table(name = "gym_exercise_catalog")
@IdClass(GymExerciseCatalog.Key.class)
public class GymExerciseCatalog {
    @Id private Long gymId;

    @Id
    @Column(columnDefinition = "text")
    private String exerciseKey;

    private Long exerciseId;

    @Column(columnDefinition = "text")
    private String displayName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode details;

    public GymExerciseCatalog() {}

    public GymExerciseCatalog(
            Long gymId, Long exerciseId, String key, String name, JsonNode details) {
        this.gymId = gymId;
        this.exerciseId = exerciseId;
        this.exerciseKey = key;
        this.displayName = name;
        this.details = details;
    }

    public String getExerciseKey() {
        return exerciseKey;
    }

    public Long getExerciseId() {
        return exerciseId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public JsonNode getDetails() {
        return details;
    }

    public static class Key implements Serializable {
        public Long gymId;
        public String exerciseKey;

        public Key() {}

        @Override
        public boolean equals(Object other) {
            return other instanceof Key k
                    && Objects.equals(gymId, k.gymId)
                    && Objects.equals(exerciseKey, k.exerciseKey);
        }

        @Override
        public int hashCode() {
            return Objects.hash(gymId, exerciseKey);
        }
    }
}
