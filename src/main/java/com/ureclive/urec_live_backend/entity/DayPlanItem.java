package com.ureclive.urec_live_backend.entity;

import jakarta.persistence.*;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "day_plan_items")
public class DayPlanItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "day_plan_id", nullable = false)
    private DayPlan dayPlan;

    @Column(nullable = false, length = 50)
    private String muscleGroup;

    @Column(nullable = false)
    private Integer targetCount = 1;

    @Column(nullable = false)
    private Integer sortOrder = 0;


    @JdbcTypeCode(SqlTypes.JSON)
    private List<PlanSetTarget> setTargets;
    public List<PlanSetTarget> getSetTargets() { return setTargets; }
    public void setSetTargets(List<PlanSetTarget> value) { setTargets = value; }

    private Integer plannedSets;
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

    public DayPlanItem() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public DayPlan getDayPlan() { return dayPlan; }
    public void setDayPlan(DayPlan dayPlan) { this.dayPlan = dayPlan; }

    public String getMuscleGroup() { return muscleGroup; }
    public void setMuscleGroup(String muscleGroup) { this.muscleGroup = muscleGroup; }

    public Integer getTargetCount() { return targetCount; }
    public void setTargetCount(Integer targetCount) { this.targetCount = targetCount; }

    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
}
