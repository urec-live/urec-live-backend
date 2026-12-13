package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;

@Entity
public class GuestAiReply {
    @Id
    private String id;
    private Instant expiresAt;

    @Column(columnDefinition = "text")
    private String reply;

    protected GuestAiReply() {}

    public GuestAiReply(String id, String reply, Instant expiresAt) {
        this.id = id;
        this.reply = reply;
        this.expiresAt = expiresAt;
    }

    public String availableReply(Instant now) {
        return expiresAt.isAfter(now) ? reply : null;
    }
}
