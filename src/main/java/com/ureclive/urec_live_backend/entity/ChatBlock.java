package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.*;
import java.io.Serializable;

@Entity
@Table(name = "chat_blocks", indexes = @Index(columnList = "blocked_username"))
@IdClass(ChatBlock.Key.class)
public class ChatBlock {
    public record Key(String blockerUsername, String blockedUsername) implements Serializable {}

    @Id
    @Column(name = "blocker_username", length = 255)
    private String blockerUsername;

    @Id
    @Column(name = "blocked_username", length = 255)
    private String blockedUsername;

    protected ChatBlock() {}
}
