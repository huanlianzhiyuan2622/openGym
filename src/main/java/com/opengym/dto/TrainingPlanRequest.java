package com.opengym.dto;

import java.util.List;

public record TrainingPlanRequest(
        String name,
        String mode,
        List<Day> days
) {

    public record Day(
            Long id,
            List<String> areas,
            List<Long> exerciseIds,
            Integer weekday
    ) {}
}
