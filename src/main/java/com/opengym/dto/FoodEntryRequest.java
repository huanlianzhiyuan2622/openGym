package com.opengym.dto;

import java.time.LocalDate;
import java.math.BigDecimal;

public record FoodEntryRequest(
        LocalDate day,
        String meal,
        Integer catalogId,
        BigDecimal grams,
        Long id
) {}
