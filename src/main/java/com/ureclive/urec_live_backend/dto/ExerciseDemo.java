package com.ureclive.urec_live_backend.dto;

import java.util.List;

/**
 * The 3D demonstration of an exercise: the same movement as a looping picture from three angles.
 *
 * @param lead the view to open on, the one that shows the movement best
 * @param loopMs how long one repetition takes
 */
public record ExerciseDemo(String lead, int loopMs, List<View> views) {

    /**
     * @param view front, side, back or top
     * @param url the animated WebP, relative to the backend ("/api/exercise-demos/…")
     * @param posterUrl its first frame, a still WebP
     */
    public record View(String view, String label, String url, String posterUrl) {}

    /** The view to open on. */
    public View leadView() {
        return views.stream().filter(v -> v.view().equals(lead)).findFirst().orElseThrow();
    }
}
