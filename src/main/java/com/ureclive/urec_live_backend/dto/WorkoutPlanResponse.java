package com.ureclive.urec_live_backend.dto;

import com.ureclive.urec_live_backend.entity.DayPlan;
import com.ureclive.urec_live_backend.entity.DayPlanItem;
import com.ureclive.urec_live_backend.entity.WorkoutPlan;
import com.ureclive.urec_live_backend.entity.WorkoutPlan.PlanVisibility;

import com.ureclive.urec_live_backend.entity.PlanSetTarget;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

public class WorkoutPlanResponse {

    private Long id;
    private String name;
    private Boolean active;
    private String visibility;
    private List<DayPlanDto> days;
    private Instant createdAt;
    private Instant updatedAt;

    public WorkoutPlanResponse() {}

    public static class DayPlanDto {
        private Long id;
        private Integer dayOfWeek;
        private String label;
        private List<DayPlanItemDto> items;

        private Integer restSeconds;
        public Integer getRestSeconds() { return restSeconds; }
        public void setRestSeconds(Integer value) { restSeconds = value; }


        public DayPlanDto() {}

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public Integer getDayOfWeek() { return dayOfWeek; }
        public void setDayOfWeek(Integer dayOfWeek) { this.dayOfWeek = dayOfWeek; }

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }

        public List<DayPlanItemDto> getItems() { return items; }
        public void setItems(List<DayPlanItemDto> items) { this.items = items; }
    }

    public static class DayPlanItemDto {
        private Long id;
        private String muscleGroup;
        private Integer targetCount;
        private Integer sortOrder;


        private Integer plannedSets;

        private List<PlanSetTarget> setTargets;
        public List<PlanSetTarget> getSetTargets() { return setTargets; }
        public void setSetTargets(List<PlanSetTarget> value) { setTargets = value; }

        public Integer getPlannedSets() { return plannedSets; }
        public void setPlannedSets(Integer value) { plannedSets = value; }

        private Integer plannedReps;
        public Integer getPlannedReps() { return plannedReps; }
        public void setPlannedReps(Integer value) { plannedReps = value; }

        private Integer restSeconds;
        public Integer getRestSeconds() { return restSeconds; }
        public void setRestSeconds(Integer value) { restSeconds = value; }

        private Double weightLbs;
        public Double getWeightLbs() { return weightLbs; }
        public void setWeightLbs(Double value) { weightLbs = value; }

        private Long exerciseId;
        private String exerciseName;
        private String equipmentType;
        public Long getExerciseId() { return exerciseId; }
        public void setExerciseId(Long value) { exerciseId = value; }
        public String getExerciseName() { return exerciseName; }
        public void setExerciseName(String value) { exerciseName = value; }
        public String getEquipmentType() { return equipmentType; }
        public void setEquipmentType(String value) { equipmentType = value; }

        public DayPlanItemDto() {}

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getMuscleGroup() { return muscleGroup; }
        public void setMuscleGroup(String muscleGroup) { this.muscleGroup = muscleGroup; }

        public Integer getTargetCount() { return targetCount; }
        public void setTargetCount(Integer targetCount) { this.targetCount = targetCount; }

        public Integer getSortOrder() { return sortOrder; }
        public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    }

    public static WorkoutPlanResponse from(WorkoutPlan plan) {
        WorkoutPlanResponse dto = new WorkoutPlanResponse();
        dto.id = plan.getId();
        dto.name = plan.getName();
        dto.active = plan.getActive();
        dto.visibility = plan.getVisibility() != null ? plan.getVisibility().name() : "PRIVATE";
        dto.createdAt = plan.getCreatedAt();
        dto.updatedAt = plan.getUpdatedAt();

        if (plan.getDayPlans() != null) {
            dto.days = plan.getDayPlans().stream().map(dp -> {
                DayPlanDto dayDto = new DayPlanDto();
                dayDto.id = dp.getId();
                dayDto.dayOfWeek = dp.getDayOfWeek();
                dayDto.label = dp.getLabel();
                dayDto.restSeconds = dp.getRestSeconds();

                if (dp.getItems() != null) {
                    dayDto.items = dp.getItems().stream().map(item -> {
                        DayPlanItemDto itemDto = new DayPlanItemDto();
                        itemDto.id = item.getId();
                        itemDto.exerciseId = item.getExerciseId();
                        itemDto.exerciseName = item.getExerciseName();
                        itemDto.equipmentType = item.getEquipmentType();
                        itemDto.muscleGroup = item.getMuscleGroup();
                        itemDto.targetCount = item.getTargetCount();
                        itemDto.plannedSets = item.getPlannedSets();
                        itemDto.setTargets = item.getSetTargets();
                        itemDto.plannedReps = item.getPlannedReps();
                        itemDto.restSeconds = item.getRestSeconds();
                        itemDto.weightLbs = item.getWeightLbs();
                        itemDto.sortOrder = item.getSortOrder();
                        return itemDto;
                    }).collect(Collectors.toList());
                }

                return dayDto;
            }).collect(Collectors.toList());
        }

        return dto;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }

    public String getVisibility() { return visibility; }
    public void setVisibility(String visibility) { this.visibility = visibility; }

    public List<DayPlanDto> getDays() { return days; }
    public void setDays(List<DayPlanDto> days) { this.days = days; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
