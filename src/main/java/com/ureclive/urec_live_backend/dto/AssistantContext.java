package com.ureclive.urec_live_backend.dto;

import com.ureclive.urec_live_backend.rag.GymChatEvidence;
import java.time.Instant;
import java.util.List;

/** Minimal assistant payload; never serialize an account or persistence entity. */
public record AssistantContext(int schemaVersion, Instant checkedAt, String username,
        Section<WorkoutPlanResponse> plan, Section<History> recentHistory,
        Section<GymInfo> gym, Section<List<GymChatEvidence.Evidence>> exerciseEvidence,
        Section<History> relevantHistory, Section<History> baselineHistory, String guidance) {
    public record Section<T>(String state, T data) {
        public static <T> Section<T> of(T data) { return new Section<>(data == null ? "missing" : "ready", data); }
        public static <T> Section<T> unavailable() { return new Section<>("unavailable", null); }
    }
    public record GymInfo(Long id, String name) {}
    public record History(Instant from, Instant to, Long exerciseId, int page, long totalElements,
            boolean hasMore, long trainingDays, long durationSeconds, List<Session> sessions) {}
    public record Session(Long id, String clientSessionId, Long exerciseId, String exerciseName,
            String muscleGroup, String loggingMode, Instant startedAt, Instant endedAt,
            Integer durationSeconds, int totalSets, List<Set> sets) {}
    public record Set(Integer number, Integer reps, Double weightLbs, Integer durationSeconds,
            Double distanceMeters) {}
}
