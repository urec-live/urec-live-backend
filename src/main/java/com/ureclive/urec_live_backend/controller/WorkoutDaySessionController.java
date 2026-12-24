package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.dto.CreateSessionRequest;
import com.ureclive.urec_live_backend.dto.SessionResponse;
import com.ureclive.urec_live_backend.service.WorkoutDaySessionService;
import com.ureclive.urec_live_backend.service.WorkoutDaySessionService.DaySessionRequest;
import com.ureclive.urec_live_backend.service.WorkoutDaySessionService.DaySessionResponse;
import com.ureclive.urec_live_backend.service.WorkoutDaySessionService.SessionCount;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * The signed-in member's workout for each day (see {@link WorkoutDaySessionService}).
 *
 * <ul>
 *   <li>GET /api/day-sessions/me?from=2026-12-14&amp;to=2026-12-20: the workouts in those days
 *   <li>GET /api/day-sessions/me/count: the session count (not shown in the app)
 *   <li>PUT /api/day-sessions/me/{clientId}: start or update a workout (Finish and Resume too)
 *   <li>PUT /api/day-sessions/me/{clientId}/history: Finish after Resume, swapping the workout's
 *       History rows for the whole workout's
 *   <li>DELETE /api/day-sessions/me/{clientId}: reset it, removing its sets from History too
 * </ul>
 */
@RestController
@RequestMapping("/api/day-sessions/me")
public class WorkoutDaySessionController {
    private final WorkoutDaySessionService sessions;

    public WorkoutDaySessionController(WorkoutDaySessionService sessions) {
        this.sessions = sessions;
    }

    @GetMapping
    public List<DaySessionResponse> list(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return sessions.list(from, to);
    }

    @GetMapping("/count")
    public SessionCount count() {
        return sessions.count();
    }

    @PutMapping("/{clientId}")
    public DaySessionResponse save(@PathVariable String clientId, @RequestBody DaySessionRequest request) {
        return sessions.save(clientId, request);
    }

    @PutMapping("/{clientId}/history")
    public List<SessionResponse> replaceHistory(
            @PathVariable String clientId, @RequestBody List<CreateSessionRequest> rows) {
        return sessions.replaceHistory(clientId, rows);
    }

    @DeleteMapping("/{clientId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@PathVariable String clientId) {
        sessions.reset(clientId);
    }
}
