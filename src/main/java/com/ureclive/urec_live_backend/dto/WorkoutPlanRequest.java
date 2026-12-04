package com.ureclive.urec_live_backend.dto;

import com.ureclive.urec_live_backend.entity.PlanSetTarget;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public class WorkoutPlanRequest {

    @NotBlank
    @Size(max = 100)
    private String name;

    @Valid
    private List<DayPlanDto> days;

    public WorkoutPlanRequest() {}

    public static class DayPlanDto {
        @NotNull
        private Integer dayOfWeek; // 1=Monday, 7=Sunday

        @Size(max = 100)
        private String label;

        @Valid
        private List<DayPlanItemDto> items;

        @jakarta.validation.constraints.Min(0)
        @jakarta.validation.constraints.Max(3600)
        private Integer restSeconds;
        public Integer getRestSeconds() { return restSeconds; }
        public void setRestSeconds(Integer value) { restSeconds = value; }


        public DayPlanDto() {}

        public Integer getDayOfWeek() { return dayOfWeek; }
        public void setDayOfWeek(Integer dayOfWeek) { this.dayOfWeek = dayOfWeek; }

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }

        public List<DayPlanItemDto> getItems() { return items; }
        public void setItems(List<DayPlanItemDto> items) { this.items = items; }
    }

    public static class DayPlanItemDto {
        @NotBlank
        private String muscleGroup;

        @NotNull
        @jakarta.validation.constraints.Min(1)
        @jakarta.validation.constraints.Max(10)
        private Integer targetCount;

        private Integer sortOrder;

        @jakarta.validation.constraints.DecimalMin("1")
        @jakarta.validation.constraints.DecimalMax("100")
        private Integer plannedSets;

        @Valid
        @Size(min = 1, max = 100)
        private List<@NotNull PlanSetTarget> setTargets;
        public List<PlanSetTarget> getSetTargets() { return setTargets; }
        public void setSetTargets(List<PlanSetTarget> value) { setTargets = value; }

        public Integer getPlannedSets() { return plannedSets; }
        public void setPlannedSets(Integer value) { plannedSets = value; }

        @jakarta.validation.constraints.DecimalMin("1")
        @jakarta.validation.constraints.DecimalMax("1000")
        private Integer plannedReps;
        public Integer getPlannedReps() { return plannedReps; }
        public void setPlannedReps(Integer value) { plannedReps = value; }

        @jakarta.validation.constraints.DecimalMin("0")
        @jakarta.validation.constraints.DecimalMax("3600")
        private Integer restSeconds;
        public Integer getRestSeconds() { return restSeconds; }
        public void setRestSeconds(Integer value) { restSeconds = value; }

        @jakarta.validation.constraints.DecimalMin("0")
        @jakarta.validation.constraints.DecimalMax("5000")
        private Double weightLbs;
        public Double getWeightLbs() { return weightLbs; }
        public void setWeightLbs(Double value) { weightLbs = value; }

        private Long exerciseId;
        public Long getExerciseId() { return exerciseId; }
        public void setExerciseId(Long value) { exerciseId = value; }

        public DayPlanItemDto() {}

        public String getMuscleGroup() { return muscleGroup; }
        public void setMuscleGroup(String muscleGroup) { this.muscleGroup = muscleGroup; }

        public Integer getTargetCount() { return targetCount; }
        public void setTargetCount(Integer targetCount) { this.targetCount = targetCount; }

        public Integer getSortOrder() { return sortOrder; }
        public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public List<DayPlanDto> getDays() { return days; }
    public void setDays(List<DayPlanDto> days) { this.days = days; }
}
