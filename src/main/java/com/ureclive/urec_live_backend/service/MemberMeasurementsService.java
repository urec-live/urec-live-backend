package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.entity.MemberMeasurements;
import com.ureclive.urec_live_backend.entity.User;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Service
@Transactional
public class MemberMeasurementsService {
    public record WeightEntry(LocalDate date, Double weightKg) {}
    public record MeasurementRecord(Double weightKg, Double heightCm, List<WeightEntry> weightHistory) {}

    private final EntityManager entities;

    public MemberMeasurementsService(EntityManager entities) {
        this.entities = entities;
    }

    public MeasurementRecord read(long userId) {
        return snapshot(load(userId));
    }

    public MeasurementRecord update(long userId, Double weightKg, Double heightCm, LocalDate date) {
        validateWeight(weightKg);
        validateRange(heightCm, 50, 275, "Height");
        if (weightKg != null) validateDate(date);
        var saved = getOrCreate(userId, load(userId));
        saved.setHeightCm(heightCm);
        saved.setWeightKg(weightKg);
        if (weightKg != null) saved.getWeightHistory().put(date, weightKg);
        return snapshot(saved);
    }

    public MeasurementRecord weighIn(long userId, WeightEntry entry) {
        validateEntry(entry);
        var saved = getOrCreate(userId, load(userId));
        saved.setWeightKg(entry.weightKg());
        saved.getWeightHistory().put(entry.date(), entry.weightKg());
        return snapshot(saved);
    }

    public MeasurementRecord importLegacy(long userId, MeasurementRecord legacy) {
        validateWeight(legacy.weightKg());
        validateRange(legacy.heightCm(), 50, 275, "Height");
        if (legacy.weightHistory() == null) throw badRequest("Weight history is required.");
        legacy.weightHistory().forEach(MemberMeasurementsService::validateEntry);

        var existing = load(userId);
        var saved = getOrCreate(userId, existing);
        if (existing == null) {
            saved.setWeightKg(legacy.weightKg());
            saved.setHeightCm(legacy.heightCm());
        }
        for (WeightEntry entry : legacy.weightHistory()) {
            saved.getWeightHistory().putIfAbsent(entry.date(), entry.weightKg());
        }
        return snapshot(saved);
    }

    private MemberMeasurements load(long userId) {
        // Serialize operations even before a measurements row exists.
        var user = entities.createNativeQuery("select id from users where id = :id for update")
                .setParameter("id", userId).getResultList();
        if (user.isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return entities.find(MemberMeasurements.class, userId);
    }

    private MemberMeasurements getOrCreate(long userId, MemberMeasurements existing) {
        if (existing != null) return existing;
        var created = new MemberMeasurements(entities.getReference(User.class, userId));
        entities.persist(created);
        return created;
    }

    private static MeasurementRecord snapshot(MemberMeasurements saved) {
        if (saved == null) return new MeasurementRecord(null, null, List.of());
        var history = saved.getWeightHistory().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new WeightEntry(entry.getKey(), entry.getValue()))
                .toList();
        return new MeasurementRecord(saved.getWeightKg(), saved.getHeightCm(), history);
    }

    private static void validateEntry(WeightEntry entry) {
        if (entry == null || entry.weightKg() == null) throw badRequest("Weight is required.");
        validateWeight(entry.weightKg());
        validateDate(entry.date());
    }

    private static void validateDate(LocalDate date) {
        if (date == null || date.getYear() < 1 || date.getYear() > 9999) {
            throw badRequest("A valid weigh-in date is required.");
        }
    }

    private static void validateWeight(Double value) {
        validateRange(value, 20, 500, "Weight");
    }

    private static void validateRange(Double value, int min, int max, String label) {
        if (value != null && (!Double.isFinite(value) || value < min || value > max)) {
            throw badRequest(label + " must be between " + min + " and " + max + ".");
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
