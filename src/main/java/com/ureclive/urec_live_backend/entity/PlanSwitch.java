package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One change of a member's current split: from which plan to which, and when.
 *
 * <p>The app's week shows days before a switch with the split that was current then, and today and
 * later with the new one, so it needs to know when each switch happened. The plan ids are plain
 * numbers, not relations: a split can be deleted later, and its switches stay (the app then shows
 * those days with no split). An empty {@code fromPlanId} means the member had no split before; an
 * empty {@code toPlanId} means the current split was deleted and none took its place.
 */
@Entity
@Table(name = "plan_switches", indexes = @Index(name = "idx_plan_switches_user_time", columnList = "user_id, switched_at"))
public class PlanSwitch {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "from_plan_id")
    private Long fromPlanId;

    @Column(name = "to_plan_id")
    private Long toPlanId;

    @Column(name = "switched_at", nullable = false)
    private Instant switchedAt;

    protected PlanSwitch() {}

    public PlanSwitch(Long userId, Long fromPlanId, Long toPlanId, Instant switchedAt) {
        this.userId = userId;
        this.fromPlanId = fromPlanId;
        this.toPlanId = toPlanId;
        this.switchedAt = switchedAt;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public Long getFromPlanId() { return fromPlanId; }
    public Long getToPlanId() { return toPlanId; }
    public Instant getSwitchedAt() { return switchedAt; }
}
