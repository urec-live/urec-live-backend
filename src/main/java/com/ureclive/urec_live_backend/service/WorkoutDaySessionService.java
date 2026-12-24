package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.dto.CreateSessionRequest;
import com.ureclive.urec_live_backend.dto.SessionResponse;
import com.ureclive.urec_live_backend.entity.DaySessionStatus;
import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.entity.WorkoutDaySession;
import com.ureclive.urec_live_backend.repository.UserRepository;
import com.ureclive.urec_live_backend.repository.WorkoutDaySessionRepository;
import com.ureclive.urec_live_backend.repository.WorkoutSessionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The member's workout for each day: starting it (the "session live" state), keeping what they
 * type into it, finishing it, resuming it after Finish, and resetting it.
 *
 * <p>The app does the work on the phone first and then sends the whole workout here, so it keeps
 * working without a connection. This class only keeps the copies and enforces the rules that must
 * hold across phones: one workout per day, and one live workout per member.
 */
@Service
public class WorkoutDaySessionService {
    /**
     * The finish activity timer: a workout nobody finishes stops counting as live this long after
     * Start, or after Resume if it was resumed.
     */
    public static final Duration FINISH_ACTIVITY_WINDOW = Duration.ofHours(12);
    /** The app's copy of a workout is a few kilobytes; this leaves plenty of room. */
    static final int MAX_DRAFT_LENGTH = 200_000;
    /** A workout has one History row per exercise; this leaves plenty of room. */
    static final int MAX_HISTORY_ROWS = 100;
    private static final Pattern CLIENT_ID = Pattern.compile("[A-Za-z0-9_-]{1,60}");
    private static final long MAX_TIMER_MS = Duration.ofDays(2).toMillis();

    /**
     * What the app sends: the whole workout, every time it changes. {@code resumedAt} is when the
     * member last pressed Resume after Finish (empty if they never did).
     */
    public record DaySessionRequest(
            LocalDate workoutDate,
            Integer dayOfWeek,
            String status,
            Long startedAt,
            Long resumedAt,
            Long finishedAt,
            Long timerElapsedMs,
            Long timerRunningSince,
            String draft,
            Long updatedAt) {}

    /** Times are epoch milliseconds, like the rest of the workout API. */
    public record DaySessionResponse(
            String clientId,
            LocalDate workoutDate,
            int dayOfWeek,
            String status,
            boolean live,
            boolean editing,
            long startedAt,
            Long resumedAt,
            long finishBy,
            Long finishedAt,
            long timerElapsedMs,
            Long timerRunningSince,
            String draft,
            long updatedAt) {}

    public record SessionCount(long sessionCount) {}

    private final WorkoutDaySessionRepository days;
    private final WorkoutSessionRepository history;
    private final WorkoutSessionService historyRows;
    private final UserRepository users;

    public WorkoutDaySessionService(
            WorkoutDaySessionRepository days,
            WorkoutSessionRepository history,
            WorkoutSessionService historyRows,
            UserRepository users) {
        this.days = days;
        this.history = history;
        this.historyRows = historyRows;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<DaySessionResponse> list(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 62)
            throw bad("Ask for at most 62 days, from a date to a later one.");
        long userId = currentUser(false).getId();
        Instant now = Instant.now();
        return days.findByUserIdAndWorkoutDateBetweenOrderByWorkoutDate(userId, from, to).stream()
                .map(session -> response(session, now))
                .toList();
    }

    @Transactional(readOnly = true)
    public SessionCount count() {
        return new SessionCount(days.countByUserId(currentUser(false).getId()));
    }

    /**
     * Creates or updates one workout. Start creates it (the session count goes up by one); every
     * later change, Finish and Resume included, updates the same row.
     */
    @Transactional
    public DaySessionResponse save(String clientId, DaySessionRequest request) {
        validateClientId(clientId);
        // Locking the member's row makes two saves from the same member wait for each other, so
        // both can't pass the "one live workout" check at the same moment.
        long userId = currentUser(true).getId();
        Instant now = Instant.now();
        var status = status(request.status());
        validate(request, now);

        var existing = days.findByUserIdAndClientId(userId, clientId);
        // Saves can arrive out of order (a retry after a newer save). Keep the newest.
        if (existing.isPresent()
                && request.updatedAt() != null
                && existing.get().getUpdatedAt().toEpochMilli() > request.updatedAt())
            return response(existing.get(), now);

        days.findByUserIdAndWorkoutDate(userId, request.workoutDate())
                .filter(other -> !other.getClientId().equals(clientId))
                .ifPresent(other -> {
                    throw conflict("This day already has a workout. Reset it to start again.");
                });

        Instant startedAt = Instant.ofEpochMilli(request.startedAt());
        // Resume makes a finished workout live again, for a fresh 12 hours from the moment it's pressed
        Instant resumedAt = request.resumedAt() == null ? null : Instant.ofEpochMilli(request.resumedAt());
        Instant finishBy = (resumedAt != null ? resumedAt : startedAt).plus(FINISH_ACTIVITY_WINDOW);
        if (status == DaySessionStatus.LIVE && now.isBefore(finishBy)) {
            days.findByUserIdAndStatusAndFinishByAfter(userId, DaySessionStatus.LIVE, now).stream()
                    .filter(other -> !other.getClientId().equals(clientId))
                    .findFirst()
                    .ifPresent(other -> {
                        throw conflict(dayName(other.getWorkoutDate())
                                + "'s workout is still live. Finish it before starting another.");
                    });
        }

        var session = existing.orElseGet(() -> new WorkoutDaySession(userId, clientId));
        session.setWorkoutDate(request.workoutDate());
        session.setDayOfWeek(request.dayOfWeek());
        session.setStatus(status);
        session.setStartedAt(startedAt);
        session.setResumedAt(resumedAt);
        session.setFinishBy(finishBy);
        boolean complete = status == DaySessionStatus.COMPLETE;
        session.setFinishedAt(complete
                ? Instant.ofEpochMilli(request.finishedAt() != null ? request.finishedAt() : now.toEpochMilli())
                : null);
        session.setTimerElapsedMs(request.timerElapsedMs() == null ? 0 : request.timerElapsedMs());
        // A finished workout's timer has stopped
        session.setTimerRunningSince(complete || request.timerRunningSince() == null
                ? null
                : Instant.ofEpochMilli(request.timerRunningSince()));
        session.setDraft(request.draft());
        session.setUpdatedAt(request.updatedAt() != null ? Instant.ofEpochMilli(request.updatedAt()) : now);
        return response(days.save(session), now);
    }

    /**
     * Reset: deletes the workout and its History rows, so it's as if it never happened. The
     * session count goes down by one. Resetting a workout that's already gone does nothing.
     */
    @Transactional
    public void reset(String clientId) {
        validateClientId(clientId);
        User user = currentUser(true);
        days.findByUserIdAndClientId(user.getId(), clientId).ifPresent(days::delete);
        // The "-" keeps "abc" from matching another workout called "abcd"
        history.deleteAll(history.findByUserAndClientSessionIdStartingWith(user, clientId + "-"));
    }

    /**
     * Finish after Resume: swaps the workout's History rows (those whose clientSessionId starts with
     * "{clientId}-", saved by the first Finish) for the rows sent, which hold the whole workout. It
     * happens in one transaction, so History shows the old rows until the new ones are in, never
     * neither and never both. If any row is refused, nothing changes. An empty list removes the
     * workout from History (every set was deleted after resuming).
     */
    @Transactional
    public List<SessionResponse> replaceHistory(String clientId, List<CreateSessionRequest> rows) {
        validateClientId(clientId);
        if (rows == null || rows.size() > MAX_HISTORY_ROWS)
            throw bad("Send at most " + MAX_HISTORY_ROWS + " exercises.");
        String prefix = clientId + "-";
        var ids = new HashSet<String>();
        for (CreateSessionRequest row : rows) {
            String id = row == null ? null : row.getClientSessionId();
            // Only this workout's rows can be swapped, so other workouts' History is never touched
            if (id == null || id.length() == prefix.length() || !id.startsWith(prefix))
                throw bad("Each row's id must be the workout's id, a dash, and the exercise.");
            if (!ids.add(id)) throw bad("Each exercise can only be sent once.");
        }
        User user = currentUser(true);
        history.deleteAll(history.findByUserAndClientSessionIdStartingWith(user, prefix));
        // The new rows reuse the old rows' ids, which must be unique per member, so the old rows
        // are deleted before the new ones are added (the transaction still makes it all one change)
        history.flush();
        var saved = new ArrayList<SessionResponse>();
        // The same checks and badges as any saved session
        for (CreateSessionRequest row : rows) saved.add(historyRows.saveSession(row, user.getUsername()));
        return saved;
    }

    private User currentUser(boolean lock) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var user = lock
                ? users.lockByUsername(authentication.getName())
                : users.findByUsername(authentication.getName());
        return user.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private static DaySessionStatus status(String value) {
        if ("LIVE".equals(value)) return DaySessionStatus.LIVE;
        if ("COMPLETE".equals(value)) return DaySessionStatus.COMPLETE;
        // EDITING exists for editing finished workouts later; until then nobody can set it
        if ("EDITING".equals(value)) throw bad("Editing a finished workout isn't available yet.");
        throw bad("Status must be LIVE or COMPLETE.");
    }

    private static void validateClientId(String clientId) {
        if (clientId == null || !CLIENT_ID.matcher(clientId).matches())
            throw bad("A workout id is 1 to 60 letters, digits, - or _.");
    }

    private static void validate(DaySessionRequest request, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate date = request.workoutDate();
        // The phone's date can be a day ahead of or behind the server's, and a future day of the
        // week can be started early, so allow a little room either side
        if (date == null || date.isBefore(today.minusDays(400)) || date.isAfter(today.plusDays(8)))
            throw bad("A valid workout date is required.");
        if (request.dayOfWeek() == null || request.dayOfWeek() != date.getDayOfWeek().getValue())
            throw bad("The day of the week doesn't match the date.");
        Long started = request.startedAt();
        if (started == null
                || started > now.plus(Duration.ofMinutes(5)).toEpochMilli()
                || started < now.minus(Duration.ofDays(400)).toEpochMilli())
            throw bad("A valid start time is required.");
        if (request.finishedAt() != null && request.finishedAt() < started)
            throw bad("A workout can't finish before it starts.");
        if (request.resumedAt() != null
                && (request.resumedAt() < started
                        || request.resumedAt() > now.plus(Duration.ofMinutes(5)).toEpochMilli()))
            throw bad("A valid resume time is required.");
        if (request.timerElapsedMs() != null
                && (request.timerElapsedMs() < 0 || request.timerElapsedMs() > MAX_TIMER_MS))
            throw bad("The session timer is out of range.");
        if (request.timerRunningSince() != null && request.timerRunningSince() < started - 60_000)
            throw bad("The session timer can't start before the workout.");
        if (request.draft() != null && request.draft().length() > MAX_DRAFT_LENGTH)
            throw bad("This workout is too large to save.");
    }

    private static DaySessionResponse response(WorkoutDaySession session, Instant now) {
        return new DaySessionResponse(
                session.getClientId(),
                session.getWorkoutDate(),
                session.getDayOfWeek(),
                session.getStatus().name(),
                session.isLive(now),
                session.getStatus() == DaySessionStatus.EDITING,
                session.getStartedAt().toEpochMilli(),
                session.getResumedAt() == null ? null : session.getResumedAt().toEpochMilli(),
                session.getFinishBy().toEpochMilli(),
                session.getFinishedAt() == null ? null : session.getFinishedAt().toEpochMilli(),
                session.getTimerElapsedMs(),
                session.getTimerRunningSince() == null ? null : session.getTimerRunningSince().toEpochMilli(),
                session.getDraft(),
                session.getUpdatedAt().toEpochMilli());
    }

    private static String dayName(LocalDate date) {
        return date.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.US);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
