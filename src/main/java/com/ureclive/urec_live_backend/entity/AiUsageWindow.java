package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;

@Entity
public class AiUsageWindow {
    @Id
    private String id;
    private Instant expiresAt;
    private int used;

    protected AiUsageWindow() {}

    public AiUsageWindow(String id, Instant expiresAt) {
        this.id = id;
        this.expiresAt = expiresAt;
    }

    public boolean charge(int limit) {
        if (used >= limit) return false;
        used++;
        return true;
    }
}
