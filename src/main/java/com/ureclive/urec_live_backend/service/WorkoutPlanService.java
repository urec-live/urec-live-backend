package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.dto.TodayPlanResponse;
import com.ureclive.urec_live_backend.dto.WorkoutPlanRequest;
import com.ureclive.urec_live_backend.dto.WorkoutPlanResponse;
import com.ureclive.urec_live_backend.entity.DayPlan;
import com.ureclive.urec_live_backend.entity.DayPlanItem;
import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.entity.WorkoutPlan;
import com.ureclive.urec_live_backend.entity.WorkoutPlan.PlanVisibility;
import com.ureclive.urec_live_backend.entity.WorkoutSession;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class WorkoutPlanService {

    private final WorkoutPlanRepository planRepository;
    private final WorkoutSessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final ExerciseCatalogService catalog;

    @Autowired
    public WorkoutPlanService(WorkoutPlanRepository planRepository,
                              WorkoutSessionRepository sessionRepository,
                              UserRepository userRepository, ExerciseCatalogService catalog) {
        this.planRepository = planRepository;
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
        this.catalog = catalog;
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

    @Transactional
    public WorkoutPlanResponse createPlan(WorkoutPlanRequest request, String username) {
        User user = userRepository.lockByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));

        // Deactivate any existing active plan
        planRepository.findByUserAndActiveTrue(user).ifPresent(existing -> {
            existing.setActive(false);
            planRepository.save(existing);
        });

        WorkoutPlan plan = new WorkoutPlan();
        plan.setUser(user);
        plan.setName(request.getName());
        plan.setActive(true);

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

        WorkoutPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new RuntimeException("Plan not found: " + planId));

        if (!plan.getUser().getId().equals(user.getId())) {
            throw new RuntimeException("Not authorized to update this plan");
        }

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

    @Transactional
    public void deletePlan(Long planId, String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));

        WorkoutPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new RuntimeException("Plan not found: " + planId));

        if (!plan.getUser().getId().equals(user.getId())) {
            throw new RuntimeException("Not authorized to delete this plan");
        }

        planRepository.delete(plan);
    }

    public List<WorkoutPlanResponse> getPublicPlans(String ownerUsername) {
        User owner = userRepository.findByUsername(ownerUsername)
                .orElseThrow(() -> new RuntimeException("User not found: " + ownerUsername));
        return planRepository.findByUserAndVisibility(owner, PlanVisibility.PUBLIC)
                .stream().map(WorkoutPlanResponse::from).toList();
    }

    @Transactional
    public WorkoutPlanResponse copyPlan(Long planId, String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));
        WorkoutPlan source = planRepository.findById(planId)
                .orElseThrow(() -> new RuntimeException("Plan not found: " + planId));
        if (source.getVisibility() != PlanVisibility.PUBLIC
                && !source.getUser().getId().equals(user.getId())) {
            throw new RuntimeException("Plan is not public");
        }

        WorkoutPlan copy = new WorkoutPlan();
        copy.setUser(user);
        copy.setName(source.getName() + " (copy)");
        copy.setActive(false);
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
}
