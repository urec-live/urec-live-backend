package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;

@Entity
public class GuestAiPreview {
    @Id
    private String credentialHash;
    private int chatUsed;
    private boolean mattUsed;
    private UUID reservation;
    private Instant reservedAt;

    protected GuestAiPreview() {}

    public GuestAiPreview(String credentialHash) {
        this.credentialHash = credentialHash;
    }

    public int chatUsed() { return chatUsed; }
    public boolean mattUsed() { return mattUsed; }
    public UUID reservation() { return reservation; }

    public boolean busy(Instant now) {
        return reservation != null && reservedAt.plusSeconds(120).isAfter(now);
    }

    public UUID reserve(Instant now) {
        reservation = UUID.randomUUID();
        reservedAt = now;
        return reservation;
    }

    public void release() { reservation = null; }
    public void countChat() { chatUsed++; }
    public void countMatt() { mattUsed = true; }
}
