package com.opengym.course;

import static com.opengym.course.CourseQueue.*;

import com.opengym.mapper.CourseMapper;
import com.opengym.mapper.CourseMapper.Booking;
import com.opengym.service.CourseService;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "opengym.course.worker", matchIfMissing = true)
public class CourseConsumer {
    private static final Logger log = LoggerFactory.getLogger(CourseConsumer.class);
    private static final Duration IDLE = Duration.ofSeconds(30);
    private final String instance = UUID.randomUUID().toString();
    private final CourseService courseService;
    private final CourseMapper courseMapper;
    private final StreamOperations<String, String, String> stream;
    private volatile boolean ready;

    public CourseConsumer(StringRedisTemplate redis, CourseService courseService, CourseMapper courseMapper) {
        this.stream = redis.opsForStream();
        this.courseService = courseService;
        this.courseMapper = courseMapper;
    }

    private void ensureGroup() {
        if (ready) return;
        try {
            stream.createGroup(STREAM, ReadOffset.from("0-0"), GROUP);
        } catch (RuntimeException error) {
            if (!NestedExceptionUtils.getMostSpecificCause(error).toString().contains("BUSYGROUP")) throw error;
        }
        ready = true;
    }

    @Scheduled(fixedDelay = 200)
    public void poll() {
        try {
            ensureGroup();
            handle(stream.read(Consumer.from(GROUP, instance), StreamReadOptions.empty().count(50),
                    StreamOffset.create(STREAM, ReadOffset.lastConsumed())));
        } catch (RuntimeException error) {
            if (ready) log.warn("抢课消费暂停，稍后重新连接", error);
            ready = false;
        }
    }

    @Scheduled(fixedDelay = 10000)
    public void recover() {
        if (!ready) return;
        // 仅接管长时间未确认的消息，避免和正常消费者争抢。
        for (var pending : stream.pending(STREAM, GROUP, Range.unbounded(), 100)) {
            if (pending.getElapsedTimeSinceLastDelivery().compareTo(IDLE) >= 0) {
                handle(stream.claim(STREAM, GROUP, instance, IDLE, pending.getId()));
            }
        }
    }

    private void handle(List<MapRecord<String, String, String>> messages) {
        if (messages == null) return;
        for (var message : messages) {
            var data = message.getValue();
            try {
                Booking request = new Booking(Long.parseLong(data.get("course")), Long.parseLong(data.get("user")),
                        data.get("ticket"), "PENDING", Long.parseLong(data.get("time")));
                courseService.consume(request, Long.parseLong(data.get("version")), message.getId().getValue());
            } catch (RuntimeException error) {
                log.warn("抢课消息 {} 未确认，等待重试", message.getId(), error);
            }
        }
    }

    @Scheduled(fixedDelay = 30000)
    public void reconcile() {
        for (var course : courseMapper.upcoming(System.currentTimeMillis())) {
            courseService.sync(course.id());
        }
    }
}
