package com.opengym.service;

import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class AchievementEventService {
    private final JdbcTemplate jdbc;

    public AchievementEventService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 签到或撤销签到时，在业务事务中登记重算事件。 */
    public void checkin(long userId, String day) {
        enqueue(userId, day, "CHECKIN_CHANGED");
    }

    /** 手工录入与食物目录共用饮食变更事件。 */
    public void food(long userId, String day) {
        enqueue(userId, day, "FOOD_CHANGED");
    }

    /** 自由训练发生变更或整场计划训练提交后登记一次事件。 */
    public void workout(long userId, String day) {
        enqueue(userId, day, "WORKOUT_CHANGED");
    }

    /** 预录也立即登记，投递器按应用自然日放行，停机跨天后仍能补算。 */
    private void enqueue(long userId, String day, String type) {
        jdbc.update("""
                INSERT INTO achievement_outbox(user_id, business_day, event_type)
                VALUES (?, ?, ?)
                """, userId, LocalDate.parse(day), type);
    }
}
