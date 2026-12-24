package com.opengym.service;

import com.opengym.mapper.StatisticsMapper;
import com.opengym.mapper.StatisticsMapper.Session;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AchievementService {
    private final JdbcTemplate jdbc;
    private final StatisticsMapper statisticsMapper;

    public AchievementService(JdbcTemplate jdbc, StatisticsMapper statisticsMapper) {
        this.jdbc = jdbc;
        this.statisticsMapper = statisticsMapper;
    }

    public record Badge(
            String code,
            String title,
            String description,
            int target,
            String icon,
            BigDecimal progress,
            LocalDate unlockedOn
    ) {}

    public record Wall(
            int unlocked,
            int total,
            List<Badge> items
    ) {}

    private record Event(
            long userId,
            String type
    ) {}

    record Result(
            BigDecimal progress,
            LocalDate date
    ) {}

    /** 加载完整成就墙或未读列表，新用户尚未重算时仍可看到所有目标。 */
    public Wall wall(long userId, boolean unreadOnly) {
        var items = jdbc.query("""
                SELECT a.code, a.title, a.description, a.target, a.icon,
                       COALESCE(u.progress, 0), u.unlocked_on
                FROM achievements a
                LEFT JOIN user_achievements u ON u.code = a.code AND u.user_id = ?
                WHERE ? = FALSE OR (u.unlocked_on IS NOT NULL AND u.read_at IS NULL)
                ORDER BY a.sort_order
                """, (rs, i) -> new Badge(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                        rs.getString(5), rs.getBigDecimal(6), rs.getObject(7, LocalDate.class)),
                userId, unreadOnly);
        int unlocked = (int) items.stream().filter(item -> item.unlockedOn() != null).count();
        return new Wall(unlocked, items.size(), items);
    }

    /** 只确认页面已展示且属于当前用户的成就，重复请求保留首次已读时间。 */
    @Transactional
    public void markRead(long userId, List<String> codes) {
        for (String code : codes) {
            jdbc.update("""
                    UPDATE user_achievements SET read_at = NOW()
                    WHERE user_id = ? AND code = ? AND unlocked_on IS NOT NULL AND read_at IS NULL
                    """, userId, code);
        }
    }

    /** 先锁定事件和用户，再建立一致性读快照。晚到的旧事件也从当前记录重算。 */
    @Transactional
    public void consume(long eventId) {
        var events = jdbc.query("""
                SELECT user_id, event_type FROM achievement_outbox
                WHERE id = ? AND status NOT IN ('DONE', 'FAILED') FOR UPDATE
                """, (rs, i) -> new Event(rs.getLong(1), rs.getString(2)), eventId);
        if (events.isEmpty()) return;
        Event event = events.get(0);
        long userId = event.userId();
        jdbc.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE", Long.class, userId);

        jdbc.update("INSERT INTO achievement_consume_log(event_id) VALUES (?)", eventId);
        String today = LocalDate.now().toString();
        if ("HISTORY_REBUILD".equals(event.type())) scheduleFutureDays(userId, today);
        var sessions = statisticsMapper.sessions(userId, today, false);
        var checkins = statisticsMapper.checkins(userId, today);
        var foodDays = statisticsMapper.foodDays(userId, today);
        for (Badge badge : wall(userId, false).items()) {
            // 永久成就冻结在达标状态，补录和删除均不覆盖首次解锁或已读时间。
            if (badge.unlockedOn() != null) continue;
            Result result = evaluate(badge.code(), badge.target(), sessions, checkins, foodDays);
            jdbc.update("""
                    INSERT INTO user_achievements(user_id, code, progress, unlocked_on)
                    VALUES (?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE progress = ?, unlocked_on = ?
                    """, userId, badge.code(), result.progress(), result.date(), result.progress(), result.date());
        }
        jdbc.update("""
                UPDATE achievement_outbox SET status = 'DONE', finished_at = NOW(), last_error = NULL
                WHERE id = ?
                """, eventId);
    }

    /** 旧版本的预录记录没有随业务写入的事件，首次补发时为每个未来日期安排一次重算。 */
    private void scheduleFutureDays(long userId, String today) {
        jdbc.update("""
                INSERT INTO achievement_outbox(user_id, event_type, business_day)
                SELECT ?, 'DAY_DUE', d.day FROM (
                    SELECT day FROM checkins WHERE user_id = ? AND day > ?
                    UNION SELECT day FROM workouts WHERE user_id = ? AND day > ?
                    UNION SELECT day FROM foods WHERE user_id = ? AND day > ?
                ) d
                """, userId, userId, today, userId, today, userId, today);
    }

    /** 输入按日期升序排列，进度封顶于目标，解锁日取第一次达到目标的业务日期。 */
    static Result evaluate(String code, int target, List<Session> sessions,
                           List<LocalDate> checkins, List<LocalDate> foodDays) {
        return switch (code) {
            case "CHECKIN_7", "CHECKIN_30" -> streak(checkins, target);
            case "FOOD_7" -> streak(foodDays, target);
            case "FIRST_WORKOUT", "WORKOUT_100" -> new Result(
                    BigDecimal.valueOf(Math.min(target, sessions.size())),
                    sessions.size() >= target ? sessions.get(target - 1).day() : null);
            case "VOLUME_10000" -> {
                BigDecimal peak = BigDecimal.ZERO;
                BigDecimal goal = BigDecimal.valueOf(target);
                for (Session session : sessions) {
                    peak = peak.max(session.volume());
                    if (peak.compareTo(goal) >= 0) yield new Result(goal, session.day());
                }
                yield new Result(peak, null);
            }
            default -> throw new IllegalArgumentException("未知成就编码 " + code);
        };
    }

    /** 同一天的多条记录已在数据库去重，遇到断档重新计数并保留历史最长值。 */
    private static Result streak(List<LocalDate> days, int target) {
        int current = 0;
        int longest = 0;
        LocalDate previous = null;
        for (var day : days) {
            current = previous != null && day.equals(previous.plusDays(1)) ? current + 1 : 1;
            if (current == target) return new Result(BigDecimal.valueOf(target), day);
            longest = Math.max(longest, current);
            previous = day;
        }
        return new Result(BigDecimal.valueOf(longest), null);
    }
}
