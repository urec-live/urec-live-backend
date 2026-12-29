package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One member's workout for one day of their week, from the moment they press Start until they
 * reset it.
 *
 * <p>While it's live, the app keeps everything typed into it here (the {@code draft}: exercises,
 * sets, rest timers), so nothing is lost when the member leaves the screen, closes the app or
 * signs in on another phone. The sets only go to History ({@code workout_sessions}) when the
 * workout finishes. Resetting deletes this row and those History rows.
 *
 * <p>A member has at most one row per date, so a day holds one workout until it's reset.
 */
@Entity
@Table(
        name = "workout_day_sessions",
        uniqueConstraints = {
            @UniqueConstraint(name = "uk_day_sessions_client", columnNames = {"user_id", "client_id"}),
            @UniqueConstraint(name = "uk_day_sessions_date", columnNames = {"user_id", "workout_date"})
        })
public class WorkoutDaySession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** The app's id for this workout; its History rows are saved as "{clientId}-{exercise}". */
    @Column(name = "client_id", nullable = false, length = 60)
    private String clientId;

    /** The day in the member's week this workout belongs to (their phone's calendar date). */
    @Column(name = "workout_date", nullable = false)
    private LocalDate workoutDate;

    /** 1 = Monday … 7 = Sunday, the same numbering as workout plans. */
    @Column(name = "day_of_week", nullable = false)
    private int dayOfWeek;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private DaySessionStatus status;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    /** The finish activity timer: 12 hours after Start or Resume it no longer counts as live. */
    @Column(name = "finish_by", nullable = false)
    private Instant finishBy;

    @Column(name = "finished_at")
    private Instant finishedAt;

    /**
     * When the member last pressed Resume on this workout after finishing it; empty if they never
     * did. The finish activity timer's 12 hours count from here instead of from Start.
     */
    @Column(name = "resumed_at")
    private Instant resumedAt;

    /** The on-screen session timer, which the member can pause: time counted before the last pause. */
    @Column(name = "timer_elapsed_ms", nullable = false)
    private long timerElapsedMs;

    /** When the session timer was last started or continued; empty while it's paused or stopped. */
    @Column(name = "timer_running_since")
    private Instant timerRunningSince;

    /** The app's copy of the workout (JSON). The server stores it as is and never reads inside it. */
    @Column(columnDefinition = "TEXT")
    private String draft;

    /** When the app last changed it; an older copy that arrives late never overwrites a newer one. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WorkoutDaySession() {}

    public WorkoutDaySession(Long userId, String clientId) {
        this.userId = userId;
        this.clientId = clientId;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getClientId() { return clientId; }
    public LocalDate getWorkoutDate() { return workoutDate; }
    public void setWorkoutDate(LocalDate value) { workoutDate = value; }
    public int getDayOfWeek() { return dayOfWeek; }
    public void setDayOfWeek(int value) { dayOfWeek = value; }
    public DaySessionStatus getStatus() { return status; }
    public void setStatus(DaySessionStatus value) { status = value; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant value) { startedAt = value; }
    public Instant getFinishBy() { return finishBy; }
    public void setFinishBy(Instant value) { finishBy = value; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant value) { finishedAt = value; }
    public Instant getResumedAt() { return resumedAt; }
    public void setResumedAt(Instant value) { resumedAt = value; }
    public long getTimerElapsedMs() { return timerElapsedMs; }
    public void setTimerElapsedMs(long value) { timerElapsedMs = value; }
    public Instant getTimerRunningSince() { return timerRunningSince; }
    public void setTimerRunningSince(Instant value) { timerRunningSince = value; }
    public String getDraft() { return draft; }
    public void setDraft(String value) { draft = value; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant value) { updatedAt = value; }

    /** The "session live" state: started, not finished, and still inside its 12-hour window. */
    public boolean isLive(Instant now) {
        return status == DaySessionStatus.LIVE && now.isBefore(finishBy);
    }
}
