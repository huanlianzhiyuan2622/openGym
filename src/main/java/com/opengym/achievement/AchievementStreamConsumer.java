package com.opengym.achievement;

import static com.opengym.achievement.AchievementOutboxPublisher.STREAM;

import com.opengym.service.AchievementService;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class AchievementStreamConsumer {
    private static final Logger log = LoggerFactory.getLogger(AchievementStreamConsumer.class);
    private static final String GROUP = "achievement-group";
    private static final Duration IDLE = Duration.ofSeconds(60);
    // 专用 Stream 只有一个消费组。原子确认和删除，避免清理尚未处理的消息。
    private static final DefaultRedisScript<Long> ACK = new DefaultRedisScript<>("""
            if redis.call('XACK', KEYS[1], ARGV[1], ARGV[2]) == 1 then
                return redis.call('XDEL', KEYS[1], ARGV[2])
            end
            return 0
            """, Long.class);

    private final String instance = UUID.randomUUID().toString();
    private final StringRedisTemplate redis;
    private final StreamOperations<String, String, String> stream;
    private final AchievementService achievements;
    private final AchievementOutboxPublisher publisher;
    private volatile boolean initialized;

    public AchievementStreamConsumer(StringRedisTemplate redis, AchievementService achievements,
                                     AchievementOutboxPublisher publisher) {
        this.redis = redis;
        this.stream = redis.opsForStream();
        this.achievements = achievements;
        this.publisher = publisher;
    }

    private synchronized void ensureGroup() {
        if (initialized) return;
        try {
            // 从头读取，避免漏掉先于消费组创建而到达的消息。
            stream.createGroup(STREAM, ReadOffset.from("0-0"), GROUP);
        } catch (RuntimeException error) {
            if (!NestedExceptionUtils.getMostSpecificCause(error).toString().contains("BUSYGROUP")) throw error;
        }
        initialized = true;
    }

    @Scheduled(fixedDelay = 500)
    public void first() {
        poll("1", false);
    }

    @Scheduled(fixedDelay = 500)
    public void second() {
        poll("2", false);
    }

    @Scheduled(fixedDelay = 15000)
    public void recover() {
        poll("recovery", true);
    }

    private void poll(String worker, boolean recover) {
        try {
            ensureGroup();
            String name = instance + "-" + worker;
            if (recover) {
                var pending = stream.pending(STREAM, GROUP, Range.unbounded(), 100);
                for (var item : pending) {
                    if (item.getElapsedTimeSinceLastDelivery().compareTo(IDLE) >= 0) {
                        handle(stream.claim(STREAM, GROUP, name, IDLE, item.getId()));
                    }
                }
            } else {
                handle(stream.read(Consumer.from(GROUP, name), StreamReadOptions.empty().count(25),
                        StreamOffset.create(STREAM, ReadOffset.lastConsumed())));
            }
        } catch (RuntimeException error) {
            // 连接中断后重新检查消费组，未确认消息留给恢复任务。
            if (initialized) log.warn("成就消费暂停：{}", error.getMessage());
            initialized = false;
        }
    }

    private void handle(List<MapRecord<String, String, String>> records) {
        if (records == null) return;
        for (var record : records) {
            long id;
            try {
                id = Long.parseLong(record.getValue().get("eventId"));
            } catch (NumberFormatException invalid) {
                // 无法关联发件箱的非法消息不能阻塞后续批次，真实事件仍可由租约重投。
                log.error("忽略缺少有效事件编号的成就消息 {}", record.getId());
                acknowledge(record);
                continue;
            }
            try {
                achievements.consume(id);
            } catch (RuntimeException error) {
                publisher.retry(id, error);
            }
            acknowledge(record);
        }
    }

    private void acknowledge(MapRecord<String, String, String> record) {
        redis.execute(ACK, List.of(STREAM), GROUP, record.getId().getValue());
    }
}
