package com.opengym.dto;

import java.util.List;

public record TrainingSessionRequest(
        String planName,
        String dayLabel,
        String mode,
        List<Exercise> exercises
) {

    public record Exercise(
            Long exerciseId,
            boolean skipped,
            Double minutes,
            List<Set> sets
    ) {}

    public record Set(
            Double reps,
            Double kg
    ) {}
}
