package com.opengym.achievement;

import java.time.LocalDate;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AchievementOutboxPublisher {
    static final String STREAM = "opengym:achievement:events";
    private static final Logger log = LoggerFactory.getLogger(AchievementOutboxPublisher.class);
    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private volatile boolean ready;
    private boolean initialized;

    public AchievementOutboxPublisher(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    /** 旧库的用户归属迁移在 ApplicationRunner 中完成，必须等应用就绪后再补发。 */
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        ready = true;
    }

    /** 唯一初始化标识永久保留，批次中断后从缺失用户继续。 */
    @Scheduled(fixedDelay = 1000)
    public void bootstrap() {
        // 仅启动时分批扫描旧用户。新用户的首次业务写入会自动触发计算。
        if (!ready || initialized) return;
        int count = jdbc.update("""
                    INSERT INTO achievement_outbox(user_id, bootstrap_user, event_type, business_day)
                    SELECT u.id, u.id, 'HISTORY_REBUILD', ? FROM users u
                    LEFT JOIN achievement_outbox o ON o.bootstrap_user = u.id
                    WHERE o.id IS NULL ORDER BY u.id LIMIT 200
                    ON DUPLICATE KEY UPDATE bootstrap_user = u.id
                    """, LocalDate.now());
        initialized = count < 200;
    }

    /** 先以条件更新抢占短租约。投递进程退出或 Redis 丢失消息时，租约到期后可再次投递。 */
    @Scheduled(fixedDelay = 1000)
    public void publish() {
        if (!ready) return;
        var ids = jdbc.queryForList("""
                SELECT id FROM achievement_outbox
                WHERE status IN ('READY', 'SENT') AND next_run <= NOW(3) AND business_day <= ?
                ORDER BY next_run, id LIMIT 100
                """, Long.class, LocalDate.now());
        for (long id : ids) {
            int claimed = jdbc.update("""
                    UPDATE achievement_outbox SET status = 'SENT', next_run = NOW(3) + INTERVAL 120 SECOND
                    WHERE id = ? AND status IN ('READY', 'SENT') AND next_run <= NOW(3)
                    """, id);
            if (claimed == 0) continue;
            try {
                redis.opsForStream().add(STREAM, Map.of("eventId", Long.toString(id)));
            } catch (RuntimeException error) {
                // Redis 整体不可用时保留任务自动重投，避免一次故障耗尽所有业务事件重试次数。
                jdbc.update("""
                        UPDATE achievement_outbox SET status = 'READY', next_run = NOW(3) + INTERVAL 10 SECOND
                        WHERE id = ? AND status = 'SENT'
                        """, id);
                log.warn("成就事件 {} 投递失败，等待 Redis 恢复：{}", id, error.getMessage());
                break;
            }
        }
    }

    /** 消费事务已回滚，单独持久化失败状态后才允许确认原消息。 */
    void retry(long id, RuntimeException error) {
        String message = error.toString();
        jdbc.update("""
                UPDATE achievement_outbox
                SET status = IF(attempts >= 4, 'FAILED', 'READY'),
                    next_run = TIMESTAMPADD(SECOND, 1 << attempts, NOW(3)),
                    attempts = attempts + 1, last_error = ?
                WHERE id = ? AND status = 'SENT'
                """, message.substring(0, Math.min(500, message.length())), id);
        log.error("成就事件 {} 消费失败", id, error);
    }

    /** 消费日志随已完成事件级联删除；保留每个用户的初始化标记。 */
    @Scheduled(cron = "0 15 3 * * *")
    public void cleanup() {
        jdbc.update("""
                DELETE FROM achievement_outbox WHERE status = 'DONE' AND bootstrap_user IS NULL
                AND finished_at < NOW() - INTERVAL 30 DAY
                """);
    }
}
