package com.ureclive.urec_live_backend.entity;

/**
 * Where a member's workout for one day stands.
 *
 * <p>LIVE: started and not finished yet. Only one workout per member can be live at a time, and a
 * live workout counts as finished once its 12-hour finish window runs out (see
 * {@link WorkoutDaySession#getFinishBy()}).
 *
 * <p>COMPLETE: finished, by the Finish button or the 12-hour window. Its sets are in History.
 *
 * <p>EDITING: reserved for editing a finished workout later. Nothing sets it yet, and the API turns
 * it away, so it stays dormant until that feature is built.
 */
public enum DaySessionStatus {
    LIVE,
    COMPLETE,
    EDITING
}
