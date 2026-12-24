package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.dto.TodayPlanResponse;
import com.ureclive.urec_live_backend.dto.WorkoutPlanRequest;
import com.ureclive.urec_live_backend.dto.WorkoutPlanResponse;
import com.ureclive.urec_live_backend.entity.DayPlan;
import com.ureclive.urec_live_backend.entity.DayPlanItem;
import com.ureclive.urec_live_backend.entity.PlanSwitch;
import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.entity.WorkoutPlan;
import com.ureclive.urec_live_backend.entity.WorkoutPlan.PlanVisibility;
import com.ureclive.urec_live_backend.entity.WorkoutSession;
import com.ureclive.urec_live_backend.repository.PlanSwitchRepository;
import com.ureclive.urec_live_backend.repository.UserRepository;
import com.ureclive.urec_live_backend.repository.WorkoutPlanRepository;
import com.ureclive.urec_live_backend.repository.WorkoutSessionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Weekly plans, which the app calls splits. A member keeps up to {@link #MAX_SPLITS} of them on the
 * Workout Splits page; one is current (active), and that's the one their week shows.
 */
@Service
public class WorkoutPlanService {

    /** The most splits a member can keep. Every way of adding one counts: new, copied or imported. */
    public static final int MAX_SPLITS = 10;
    /** How far back the app can ask for switches. It only needs the current week. */
    static final Duration MAX_SWITCH_HISTORY = Duration.ofDays(31);
    /** The plan name's column length. */
    private static final int MAX_NAME_LENGTH = 100;

    /**
     * An 11th split. The controller answers 409 with the code "SPLIT_LIMIT", so the app can tell it
     * apart from the guest import's other 409 ("an active workout plan already exists").
     */
    public static class SplitLimitException extends RuntimeException {
        public SplitLimitException() {
            super("You have " + MAX_SPLITS + " splits. Delete one to add another.");
        }
    }

    /** One change of the current split: plan ids (either can be empty, see PlanSwitch) and when. */
    public record SplitSwitch(Long fromPlanId, Long toPlanId, Instant at) {}

    /** What the Workout Splits page shows: the limit, the splits (oldest first) and recent switches. */
    public record SplitList(int limit, List<WorkoutPlanResponse> splits, List<SplitSwitch> switches) {}

    private final WorkoutPlanRepository planRepository;
    private final WorkoutSessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final ExerciseCatalogService catalog;
    private final PlanSwitchRepository planSwitches;

    @Autowired
    public WorkoutPlanService(WorkoutPlanRepository planRepository,
                              WorkoutSessionRepository sessionRepository,
                              UserRepository userRepository, ExerciseCatalogService catalog,
                              PlanSwitchRepository planSwitches) {
        this.planRepository = planRepository;
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
        this.catalog = catalog;
        this.planSwitches = planSwitches;
    }

    @Transactional
    public void importGuestPlan(WorkoutPlanRequest request, UUID importId, String username, Long replacePlanId) {
        User user = userRepository.lockByUsername(username).orElseThrow();
        String id = importId.toString();
        if (planRepository.findByUserAndGuestImportId(user, id).isPresent()) return;
        Long current = planRepository.findByUserAndActiveTrue(user).map(WorkoutPlan::getId).orElse(null);
        if (current != null && !Objects.equals(current, replacePlanId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An active workout plan already exists");
        }
        var created = createPlan(request, username);
        var plan = planRepository.findById(created.getId()).orElseThrow();
        plan.setGuestImportId(id);
        plan.setVisibility(PlanVisibility.PRIVATE);
    }

    /** Saves a new split and makes it current: what POST /api/plans does without makeCurrent=false. */
    @Transactional
    public WorkoutPlanResponse createPlan(WorkoutPlanRequest request, String username) {
        return createPlan(request, username, true);
    }

    /**
     * Saves a new split. With {@code makeCurrent} it also becomes the current split, and the old
     * current one stays in the list, switched off (older apps expect this). Without it (Finalize on
     * the Workout Splits page) the current split stays, unless there's none: then the new one becomes
     * current anyway. A name another split already has gets a number ("Push Pull Legs 2"), and an
     * 11th split is refused.
     */
    @Transactional
    public WorkoutPlanResponse createPlan(WorkoutPlanRequest request, String username, boolean makeCurrent) {
        // Locked, so two phones adding splits at once can't both get under the limit
        User user = userRepository.lockByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));
        List<WorkoutPlan> splits = planRepository.findSplits(user);
        checkRoom(splits);
        WorkoutPlan current = planRepository.findByUserAndActiveTrue(user).orElse(null);
        boolean becomesCurrent = makeCurrent || current == null;

        // The old current split is switched off but stays in the list
        if (becomesCurrent && current != null) {
            current.setActive(false);
            current.setListed(true);
            planRepository.save(current);
        }

        WorkoutPlan plan = new WorkoutPlan();
        plan.setUser(user);
        plan.setName(uniqueName(splits, request.getName()));
        plan.setActive(becomesCurrent);
        plan.setListed(true);

        if (request.getDays() != null) {
            for (WorkoutPlanRequest.DayPlanDto dayDto : request.getDays()) {
                DayPlan dayPlan = new DayPlan();
                dayPlan.setPlan(plan);
                dayPlan.setDayOfWeek(dayDto.getDayOfWeek());
                dayPlan.setLabel(dayDto.getLabel());
                dayPlan.setRestSeconds(dayDto.getRestSeconds());

                if (dayDto.getItems() != null) {
                    int sortIdx = 0;
                    for (WorkoutPlanRequest.DayPlanItemDto itemDto : dayDto.getItems()) {
                        DayPlanItem item = new DayPlanItem();
                        item.setDayPlan(dayPlan);
                        item.setMuscleGroup(itemDto.getMuscleGroup());
                        if (itemDto.getExerciseId() != null) {
                            var exercise = catalog.get(itemDto.getExerciseId());
                            item.setExerciseId(exercise.id());
                            item.setExerciseName(exercise.name());
                            item.setEquipmentType(exercise.equipmentType());
                            item.setMuscleGroup(exercise.muscleGroup());
                        }
                        item.setTargetCount(itemDto.getTargetCount());
                        item.setPlannedSets(itemDto.getPlannedSets());
                        item.setSetTargets(itemDto.getSetTargets());
                        item.setPlannedReps(itemDto.getPlannedReps());
                        item.setRestSeconds(itemDto.getRestSeconds());
                        item.setWeightLbs(itemDto.getWeightLbs());
                        item.setSortOrder(itemDto.getSortOrder() != null ? itemDto.getSortOrder() : sortIdx);
                        dayPlan.getItems().add(item);
                        sortIdx++;
                    }
                }

                plan.getDayPlans().add(dayPlan);
            }
        }

        WorkoutPlan saved = planRepository.save(plan);
        if (becomesCurrent) recordSwitch(user, current == null ? null : current.getId(), saved.getId());
        return WorkoutPlanResponse.from(saved);
    }

    /**
     * The Workout Splits page: the member's splits, oldest first, and the switches since
     * {@code since} (the app asks from the start of its week, and at most 31 days back), so the
     * week can show earlier days with the split that was current then.
     */
    @Transactional(readOnly = true)
    public SplitList getSplits(String username, Instant since) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));
        Instant now = Instant.now();
        Instant earliest = now.minus(MAX_SWITCH_HISTORY);
        Instant from = since == null ? now.minus(Duration.ofDays(8)) : since.isBefore(earliest) ? earliest : since;
        List<SplitSwitch> switches = planSwitches
                .findByUserIdAndSwitchedAtGreaterThanEqualOrderBySwitchedAtAscIdAsc(user.getId(), from).stream()
                .map(change -> new SplitSwitch(change.getFromPlanId(), change.getToPlanId(), change.getSwitchedAt()))
                .toList();
        List<WorkoutPlanResponse> splits = planRepository.findSplits(user).stream()
                .map(WorkoutPlanResponse::from)
                .toList();
        return new SplitList(MAX_SPLITS, splits, switches);
    }

    /**
     * Makes one of the member's splits the current one (tapping it on the Workout Splits page). The
     * old current split is switched off and stays in the list. Workouts already started keep their
     * own exercises; the app shows days before the switch with the old split.
     */
    @Transactional
    public WorkoutPlanResponse activatePlan(Long planId, String username) {
        User user = userRepository.lockByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));
        WorkoutPlan plan = ownPlan(planId, user);
        if (Boolean.TRUE.equals(plan.getActive())) return WorkoutPlanResponse.from(plan);
        // Plans from before the Workout Splits page stay hidden, so they can't be switched to either
        if (!Boolean.TRUE.equals(plan.getListed())) throw planNotFound();
        WorkoutPlan current = planRepository.findByUserAndActiveTrue(user).orElse(null);
        if (current != null) {
            current.setActive(false);
            current.setListed(true);
            planRepository.save(current);
        }
        plan.setActive(true);
        WorkoutPlan saved = planRepository.save(plan);
        recordSwitch(user, current == null ? null : current.getId(), saved.getId());
        return WorkoutPlanResponse.from(saved);
    }

    public WorkoutPlanResponse getActivePlan(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));

        WorkoutPlan plan = planRepository.findByUserAndActiveTrue(user)
                .orElse(null);

        return plan != null ? WorkoutPlanResponse.from(plan) : null;
    }

    @Transactional
    public WorkoutPlanResponse updatePlan(Long planId, WorkoutPlanRequest request, String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));

        // 404 when it's gone, for example deleted on another phone
        WorkoutPlan plan = ownPlan(planId, user);

        // A rename keeps the name as typed; only new splits get a number when the name is taken
        plan.setName(request.getName());

        // Clear and flush first so orphan deletes execute before new inserts,
        // avoiding the unique constraint on (plan_id, day_of_week).
        plan.getDayPlans().clear();
        planRepository.saveAndFlush(plan);

        if (request.getDays() != null) {
            for (WorkoutPlanRequest.DayPlanDto dayDto : request.getDays()) {
                DayPlan dayPlan = new DayPlan();
                dayPlan.setPlan(plan);
                dayPlan.setDayOfWeek(dayDto.getDayOfWeek());
                dayPlan.setLabel(dayDto.getLabel());
                dayPlan.setRestSeconds(dayDto.getRestSeconds());

                if (dayDto.getItems() != null) {
                    int sortIdx = 0;
                    for (WorkoutPlanRequest.DayPlanItemDto itemDto : dayDto.getItems()) {
                        DayPlanItem item = new DayPlanItem();
                        item.setDayPlan(dayPlan);
                        item.setMuscleGroup(itemDto.getMuscleGroup());
                        if (itemDto.getExerciseId() != null) {
                            var exercise = catalog.get(itemDto.getExerciseId());
                            item.setExerciseId(exercise.id());
                            item.setExerciseName(exercise.name());
                            item.setEquipmentType(exercise.equipmentType());
                            item.setMuscleGroup(exercise.muscleGroup());
                        }
                        item.setTargetCount(itemDto.getTargetCount());
                        item.setPlannedSets(itemDto.getPlannedSets());
                        item.setSetTargets(itemDto.getSetTargets());
                        item.setPlannedReps(itemDto.getPlannedReps());
                        item.setRestSeconds(itemDto.getRestSeconds());
                        item.setWeightLbs(itemDto.getWeightLbs());
                        item.setSortOrder(itemDto.getSortOrder() != null ? itemDto.getSortOrder() : sortIdx);
                        dayPlan.getItems().add(item);
                        sortIdx++;
                    }
                }

                plan.getDayPlans().add(dayPlan);
            }
        }

        WorkoutPlan saved = planRepository.save(plan);
        return WorkoutPlanResponse.from(saved);
    }

    /**
     * Deletes one of the member's plans with its days and exercises. Deleting the current split
     * leaves none until the member picks one, and that's recorded as a switch to nothing. Workouts
     * already started or logged keep their own copies. A plan that's already gone (deleted on another
     * phone) is a 404, which the app counts as done.
     */
    @Transactional
    public void deletePlan(Long planId, String username) {
        User user = userRepository.lockByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));
        WorkoutPlan plan = ownPlan(planId, user);
        boolean wasCurrent = Boolean.TRUE.equals(plan.getActive());
        planRepository.delete(plan);
        if (wasCurrent) recordSwitch(user, planId, null);
    }

    public List<WorkoutPlanResponse> getPublicPlans(String ownerUsername) {
        User owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new RuntimeException("User not found: " + ownerUsername));
        return planRepository.findByUserAndVisibility(owner, PlanVisibility.PUBLIC)
                .stream().map(WorkoutPlanResponse::from).toList();
    }

    /** Copies a public plan (or one of the member's own) into their splits, switched off. */
    @Transactional
    public WorkoutPlanResponse copyPlan(Long planId, String username) {
        User user = userRepository.lockByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));
        WorkoutPlan source = planRepository.findById(planId)
                .orElseThrow(() -> new RuntimeException("Plan not found: " + planId));
        if (source.getVisibility() != PlanVisibility.PUBLIC
                && !source.getUser().getId().equals(user.getId())) {
            throw new RuntimeException("Plan is not public");
        }
        List<WorkoutPlan> splits = planRepository.findSplits(user);
        checkRoom(splits);

        WorkoutPlan copy = new WorkoutPlan();
        copy.setUser(user);
        copy.setName(uniqueName(splits, withSuffix(source.getName(), " (copy)")));
        copy.setActive(false);
        copy.setListed(true);
        copy.setVisibility(PlanVisibility.PRIVATE);

        for (DayPlan srcDay : source.getDayPlans()) {
            DayPlan dayPlan = new DayPlan();
            dayPlan.setPlan(copy);
            dayPlan.setDayOfWeek(srcDay.getDayOfWeek());
            dayPlan.setLabel(srcDay.getLabel());
            dayPlan.setRestSeconds(srcDay.getRestSeconds());
            for (DayPlanItem srcItem : srcDay.getItems()) {
                DayPlanItem item = new DayPlanItem();
                item.setDayPlan(dayPlan);
                item.setMuscleGroup(srcItem.getMuscleGroup());
                item.setExerciseId(srcItem.getExerciseId());
                item.setExerciseName(srcItem.getExerciseName());
                item.setEquipmentType(srcItem.getEquipmentType());
                item.setTargetCount(srcItem.getTargetCount());
                item.setPlannedSets(srcItem.getPlannedSets());
                item.setSetTargets(srcItem.getSetTargets());
                item.setPlannedReps(srcItem.getPlannedReps());
                item.setRestSeconds(srcItem.getRestSeconds());
                item.setWeightLbs(srcItem.getWeightLbs());
                item.setSortOrder(srcItem.getSortOrder());
                dayPlan.getItems().add(item);
            }
            copy.getDayPlans().add(dayPlan);
        }

        return WorkoutPlanResponse.from(planRepository.save(copy));
    }

    @Transactional
    public WorkoutPlanResponse updateVisibility(Long planId, String visibility, String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));
        WorkoutPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new RuntimeException("Plan not found: " + planId));
        if (!plan.getUser().getId().equals(user.getId())) {
            throw new RuntimeException("Not authorized to update this plan");
        }
        plan.setVisibility(PlanVisibility.valueOf(visibility));
        return WorkoutPlanResponse.from(planRepository.save(plan));
    }

    public TodayPlanResponse getTodayPlan(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));

        Optional<WorkoutPlan> optPlan = planRepository.findByUserAndActiveTrue(user);
        if (optPlan.isEmpty()) {
            return null;
        }

        WorkoutPlan plan = optPlan.get();
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        int todayDow = today.getDayOfWeek().getValue(); // 1=Monday, 7=Sunday (ISO)

        // Find day plan for today
        DayPlan todayDayPlan = plan.getDayPlans().stream()
                .filter(dp -> dp.getDayOfWeek().equals(todayDow))
                .findFirst()
                .orElse(null);

        if (todayDayPlan == null) {
            // No plan for today (rest day)
            return null;
        }

        // Get today's completed sessions to calculate completion
        Instant startOfDay = today.atStartOfDay(zone).toInstant();
        Instant endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant();

        List<WorkoutSession> todaySessions = sessionRepository.findByUserAndStartedAtBetween(
                user, startOfDay, endOfDay);

        todaySessions = todaySessions.stream().filter(s -> s.getEndedAt() != null).toList();

        // Count completed exercises per muscle group
        Map<String, Long> completedByMuscle = todaySessions.stream()
                .collect(Collectors.groupingBy(
                        s -> s.getMuscleGroup() != null ? s.getMuscleGroup() : "General",
                        Collectors.counting()
                ));

        // Build response
        TodayPlanResponse response = new TodayPlanResponse();
        response.setDayOfWeek(todayDow);
        response.setLabel(todayDayPlan.getLabel());
        response.setPlanName(plan.getName());
        response.setPlanActive(true);

        List<TodayPlanResponse.TodayGoalItem> items = new ArrayList<>();
        for (DayPlanItem planItem : todayDayPlan.getItems()) {
            int completed = completedByMuscle.getOrDefault(planItem.getMuscleGroup(), 0L).intValue();
            if (planItem.getExerciseId() != null) {
                completed = (int) todaySessions.stream()
                        .filter(s -> s.getExercise() != null
                                && planItem.getExerciseId().equals(s.getExercise().getId())).count();
            }
            var goal = new TodayPlanResponse.TodayGoalItem(
                    planItem.getMuscleGroup(),
                    planItem.getTargetCount(),
                    completed
            );
            goal.setExerciseId(planItem.getExerciseId());
            goal.setExerciseName(planItem.getExerciseName());
            goal.setEquipmentType(planItem.getEquipmentType());
            items.add(goal);
        }

        response.setItems(items);
        return response;
    }

    /** One of this member's plans, or a 404: someone else's plan answers the same as a missing one. */
    private WorkoutPlan ownPlan(Long planId, User user) {
        return planRepository.findById(planId)
                .filter(plan -> plan.getUser().getId().equals(user.getId()))
                .orElseThrow(WorkoutPlanService::planNotFound);
    }

    private static ResponseStatusException planNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Plan not found");
    }

    /** Refuses an 11th split. Call it with the member locked, so the count can't change meanwhile. */
    private static void checkRoom(List<WorkoutPlan> splits) {
        if (splits.size() >= MAX_SPLITS) throw new SplitLimitException();
    }

    /**
     * The name as typed, or with the first free number after it when another split has it already
     * (ignoring case and spaces at the ends): "Push Pull Legs 2", then " 3". The name is shortened
     * when the number wouldn't fit in 100 characters.
     */
    static String uniqueName(List<WorkoutPlan> splits, String requested) {
        String name = withSuffix(requested, "");
        Set<String> taken = splits.stream()
                .map(plan -> nameKey(plan.getName()))
                .collect(Collectors.toSet());
        if (!taken.contains(nameKey(name))) return name;
        for (int number = 2; ; number++) {
            String candidate = withSuffix(name, " " + number);
            if (!taken.contains(nameKey(candidate))) return candidate;
        }
    }

    /** The name (trimmed) and the suffix, with the name shortened so both fit in 100 characters. */
    private static String withSuffix(String name, String suffix) {
        String stem = name == null ? "" : name.trim();
        int room = MAX_NAME_LENGTH - suffix.length();
        if (stem.length() > room) stem = stem.substring(0, room).trim();
        return stem + suffix;
    }

    private static String nameKey(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    /** Remembers that the current split changed, so the app can show earlier days with the old one. */
    private void recordSwitch(User user, Long fromPlanId, Long toPlanId) {
        planSwitches.save(new PlanSwitch(user.getId(), fromPlanId, toPlanId, Instant.now()));
    }
}
