package com.opengym.service;

import com.opengym.mapper.StatisticsMapper;
import com.opengym.mapper.StatisticsMapper.Session;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class DailyStatisticsService {
    private final StatisticsMapper statisticsMapper;

    public DailyStatisticsService(StatisticsMapper statisticsMapper) {
        this.statisticsMapper = statisticsMapper;
    }

    public record Summary(
            boolean checked,
            int checkinStreak,
            int workoutSessions,
            int exerciseCount,
            int totalSets,
            long totalReps,
            BigDecimal totalVolumeKg,
            BigDecimal timedMinutes,
            BigDecimal totalCalories,
            boolean hasFoodRecords
    ) {}

    /** 使用日志所在事务的同一快照，未签到的日期连续天数为零。 */
    public Summary summarize(long userId, LocalDate day, boolean checked, List<Map<String, Object>> foods) {
        var sessions = statisticsMapper.sessions(userId, day.toString(), true);
        int streak = 0;
        if (checked) {
            var days = statisticsMapper.checkins(userId, day.toString());
            for (int i = days.size() - 1; i >= 0 && days.get(i).equals(day.minusDays(streak)); i--) {
                streak++;
            }
        }
        var calories = foods.stream()
                .map(food -> new BigDecimal(food.get("kcal").toString()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Summary(
                checked, streak, sessions.size(),
                sessions.stream().mapToInt(Session::exercises).sum(),
                sessions.stream().mapToInt(Session::groups).sum(),
                sessions.stream().mapToLong(Session::reps).sum(),
                sessions.stream().map(Session::volume).reduce(BigDecimal.ZERO, BigDecimal::add),
                sessions.stream().map(Session::minutes).reduce(BigDecimal.ZERO, BigDecimal::add),
                calories, !foods.isEmpty());
    }
}
