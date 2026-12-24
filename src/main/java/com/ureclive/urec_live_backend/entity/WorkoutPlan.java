package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "workout_plans", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "guest_import_id"}))
public class WorkoutPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "guest_import_id", length = 36)
    private String guestImportId;

    public void setGuestImportId(String id) { guestImportId = id; }

    @Column(nullable = false, length = 100)
    private String name;

    /** The member's current split: what their week shows. At most one plan per member is active. */
    @Column(nullable = false)
    private Boolean active = true;

    /**
     * Shown on the Workout Splits page, and counted toward its limit. Plans from before that page
     * (the ones an older Finalize switched off) stay hidden unless they're current, so the page lists
     * plans that are listed or active. The default fills existing rows when the column is added.
     */
    @Column(nullable = false, columnDefinition = "boolean default false")
    private Boolean listed = false;

    @OneToMany(mappedBy = "plan", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("dayOfWeek ASC")
    private List<DayPlan> dayPlans = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, columnDefinition = "varchar(10) default 'PRIVATE'")
    private PlanVisibility visibility = PlanVisibility.PRIVATE;

    @Column(updatable = false)
    private Instant createdAt;

    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public WorkoutPlan() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }

    public Boolean getListed() { return listed; }
    public void setListed(Boolean listed) { this.listed = listed; }

    public List<DayPlan> getDayPlans() { return dayPlans; }
    public void setDayPlans(List<DayPlan> dayPlans) { this.dayPlans = dayPlans; }

    public PlanVisibility getVisibility() { return visibility; }
    public void setVisibility(PlanVisibility visibility) { this.visibility = visibility; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }

    public enum PlanVisibility { PRIVATE, PUBLIC }
}
