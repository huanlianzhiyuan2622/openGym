package com.opengym.mapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface StatisticsMapper {
    record Session(
            LocalDate day,
            int exercises,
            int groups,
            long reps,
            BigDecimal volume,
            BigDecimal minutes
    ) {}

    /** 日期和场次共同分组，空场次编号使当日所有自由动作归为一场。先汇总每个动作以免时长重复。 */
    @Select("""
            <script>
            SELECT CAST(d.day AS DATE) AS day, COUNT(*) AS exercises, SUM(d.group_count) AS group_count,
                   SUM(d.reps) AS reps, SUM(d.volume) AS volume, SUM(d.minutes) AS minutes
            FROM (
                SELECT w.day, w.id, link.session_id, COUNT(s.seq) AS group_count,
                       COALESCE(SUM(s.reps), 0) AS reps,
                       COALESCE(SUM(s.reps * CAST(s.kg AS DECIMAL(30, 9))), 0) AS volume,
                       COALESCE(w.minutes, 0) AS minutes
                FROM workouts w
                LEFT JOIN training_session_workouts link ON link.workout_id = w.id
                LEFT JOIN sets s ON s.workout = w.id
                WHERE w.user_id = #{userId} AND w.day &lt;= #{end}
                <if test="singleDay">AND w.day = #{end}</if>
                GROUP BY w.id, w.day, link.session_id, w.minutes
            ) d
            GROUP BY d.day, d.session_id ORDER BY d.day
            </script>
            """)
    List<Session> sessions(long userId, String end, boolean singleDay);

    @Select("SELECT CAST(day AS DATE) AS day FROM checkins WHERE user_id = #{userId} AND day <= #{end} ORDER BY day")
    List<LocalDate> checkins(long userId, String end);

    @Select("SELECT DISTINCT CAST(day AS DATE) AS day FROM foods WHERE user_id = #{userId} AND day <= #{end} ORDER BY day")
    List<LocalDate> foodDays(long userId, String end);
}
