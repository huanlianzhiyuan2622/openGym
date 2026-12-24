package com.opengym.service;

import static com.opengym.service.AchievementService.evaluate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.opengym.mapper.StatisticsMapper;
import com.opengym.mapper.StatisticsMapper.Session;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AchievementServiceTest {
    private final LocalDate start = LocalDate.of(2024, 2, 27);

    private Session session(int offset, int kg) {
        return new Session(start.plusDays(offset), 2, 3, 30, BigDecimal.valueOf(kg), BigDecimal.TEN);
    }

    @Test
    void streakUsesFirstQualifyingDateAcrossLeapDayAndMonth() {
        var dates = start.datesUntil(start.plusDays(35)).toList();
        assertEquals(start.plusDays(6), evaluate("CHECKIN_7", 7, List.of(), dates, List.of()).date());
        assertEquals(start.plusDays(29), evaluate("CHECKIN_30", 30, List.of(), dates, List.of()).date());
        assertEquals(start.plusDays(6), evaluate("FOOD_7", 7, List.of(), List.of(), dates).date());
    }

    @Test
    void longestRunSurvivesGapsAndBackfill() {
        var dates = List.of(start, start.plusDays(1), start.plusDays(3));
        var result = evaluate("CHECKIN_7", 7, List.of(), dates, List.of());
        assertEquals(BigDecimal.valueOf(2), result.progress());
        assertNull(result.date());
    }

    @Test
    void volumeDoesNotCombineDifferentSessions() {
        var sessions = List.of(session(0, 6000), session(0, 8000));
        var result = evaluate("VOLUME_10000", 10000, sessions, List.of(), List.of());
        assertNull(result.date());
        assertEquals(BigDecimal.valueOf(8000), result.progress());
        assertEquals(start, evaluate("FIRST_WORKOUT", 1, sessions, List.of(), List.of()).date());
        assertEquals(start, evaluate("VOLUME_10000", 10000,
                List.of(session(0, 10000), session(1, 11000)), List.of(), List.of()).date());
    }

    @Test
    void hundredthSessionDefinesUnlockDate() {
        var sessions = IntStream.range(0, 101).mapToObj(i -> session(i, 0)).toList();
        assertEquals(start.plusDays(99), evaluate("WORKOUT_100", 100, sessions, List.of(), List.of()).date());
    }

    @Test
    void dailySummarySeparatesZeroCaloriesFromMissingFood() {
        var mapper = mock(StatisticsMapper.class);
        var stats = new DailyStatisticsService(mapper);
        var empty = stats.summarize(1, start, false, List.of());
        assertFalse(empty.hasFoodRecords());
        assertEquals(0, empty.workoutSessions());
        when(mapper.sessions(1, start.toString(), true)).thenReturn(List.of(session(0, 20), session(0, 30)));
        when(mapper.checkins(1, start.toString())).thenReturn(List.of(start.minusDays(3), start.minusDays(1), start));
        var summary = stats.summarize(1, start, true, List.of(Map.of("kcal", 0)));
        assertTrue(summary.hasFoodRecords());
        assertEquals(2, summary.checkinStreak());
        assertEquals(2, summary.workoutSessions());
        assertEquals(6, summary.totalSets());
        assertEquals(60, summary.totalReps());
        assertEquals(BigDecimal.valueOf(50), summary.totalVolumeKg());
    }
}
