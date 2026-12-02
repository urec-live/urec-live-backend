package com.ureclive.urec_live_backend.entity;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record PlanSetTarget(
        @Min(1) @Max(1000) Integer reps,
        @DecimalMin("0") @DecimalMax("5000") Double weightLbs
) {}
