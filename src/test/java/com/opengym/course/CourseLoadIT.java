package com.opengym.course;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opengym.mapper.CourseMapper;
import com.opengym.service.AuthService;
import com.opengym.service.CourseService;
import com.opengym.service.CourseService.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:13316/course_test",
        "spring.datasource.username=${COURSE_TEST_USER:root}",
        "spring.datasource.password=${COURSE_TEST_PASSWORD:}",
        "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=16389",
        "spring.data.redis.database=0", "spring.data.redis.password=",
        "opengym.course.admin-user-ids=1", "opengym.course.worker=false"
})
class CourseLoadIT {
    @Autowired CourseService courses;
    @Autowired CourseMapper courseMapper;
    @Autowired StringRedisTemplate redis;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;
    private CourseConsumer consumer;
    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @BeforeEach
    void prepare() {
        consumer = new CourseConsumer(redis, courses, courseMapper);
        jdbc.batchUpdate("INSERT IGNORE INTO users(id, phone) VALUES (?, ?)",
                java.util.stream.IntStream.rangeClosed(1, 1000)
                        .mapToObj(i -> new Object[]{i, "+86139" + String.format("%08d", i)}).toList());
    }

    private Draft draft(int seats, long delay) {
        long now = System.currentTimeMillis();
        return new Draft("单车", "李教练", "二楼", seats, now + delay, now + 3600000, now + 7200000);
    }

    @Test
    void load() throws Exception {
        long id = courses.publish(1, draft(10, -10000));
        assertEquals(10, courses.list(1).courses().stream()
                .filter(card -> card.course().id() == id).findFirst().orElseThrow().remaining());
        var results = race(id, 1000, false);
        assertEquals(10, results.stream().filter(r -> r.ticket() != null).count());
        assertEquals(990, results.stream().filter(r -> "FULL".equals(r.status())).count());
        consumer.poll();
        assertEquals(10, courseMapper.get(id).booked());
        assertEquals(10, courseMapper.roster(id).size());
        assertEquals("0", redis.opsForValue().get("course:stock:" + id));
        System.out.println("Confirmed=10, remaining=0");

        long next = courses.publish(1, draft(10, -10000));
        assertEquals(1, new HashSet<>(race(next, 100, true)).size());
        consumer.poll();
        assertEquals(1, courseMapper.get(next).booked());
        assertEquals("9", redis.opsForValue().get("course:stock:" + next));
    }

    private List<Result> race(long id, int count, boolean same) throws Exception {
        var pool = Executors.newFixedThreadPool(100);
        var jobs = new ArrayList<Callable<Result>>();
        var times = new ConcurrentLinkedQueue<Long>();
        for (int i = 1; i <= count; i++) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/courses/" + id + "/grab"))
                    .header("Authorization", "Bearer " + auth.createSession(same ? 1 : i))
                    .timeout(Duration.ofSeconds(30)).POST(HttpRequest.BodyPublishers.noBody()).build();
            jobs.add(() -> {
                long start = System.nanoTime();
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                times.add(System.nanoTime() - start);
                assertEquals(200, response.statusCode(), response.body());
                return json.readValue(response.body(), Result.class);
            });
        }
        try {
            long start = System.nanoTime();
            var futures = pool.invokeAll(jobs);
            double seconds = (System.nanoTime() - start) / 1e9;
            var results = new ArrayList<Result>();
            for (var future : futures) results.add(future.get());
            double p95 = times.stream().sorted().toList().get(count * 95 / 100 - 1) / 1e6;
            System.out.printf("HTTP n=%d time=%.3fs rate=%.1f/s p95=%.1fms%n", count, seconds, count / seconds, p95);
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void reclaimAfterWorkerStops() {
        consumer.poll();
        long id = courses.publish(1, draft(1, -10000));
        String ticket = courses.grab(1, id).ticket();
        // 模拟老进程读取后退出，通过 IDLE 设置已等待时间，无需真的睡眠 30 秒。
        String script = """
                local batch = redis.call('XREADGROUP', 'GROUP', ARGV[1], 'stopped', 'COUNT', 1,
                    'STREAMS', KEYS[1], '>')
                local mid = batch[1][2][1][1]
                redis.call('XCLAIM', KEYS[1], ARGV[1], 'stopped', 0, mid, 'IDLE', 31000)
                return mid
                """;
        assertNotNull(redis.execute(new DefaultRedisScript<>(script, String.class),
                List.of(CourseQueue.STREAM), CourseQueue.GROUP));
        var restarted = new CourseConsumer(redis, courses, courseMapper);
        restarted.poll();
        restarted.recover();
        assertEquals("CONFIRMED", courses.result(1, ticket).status());
        assertEquals(1, courseMapper.get(id).booked());
        assertEquals(0L, redis.opsForStream().size(CourseQueue.STREAM));
        redis.delete(List.of("course:stock:" + id, "course:users:" + id));
        courses.sync(id);
        assertEquals("FULL", courses.grab(2, id).status());
        assertEquals(ticket, courses.grab(1, id).ticket());
        assertFalse(courses.mine(1).isEmpty());
    }

    @Test
    void recoveryAndCancellation() {
        assertThrows(ResponseStatusException.class, () -> courses.publish(2, draft(1, 0)));
        long early = courses.publish(1, draft(1, 60000));
        assertEquals("EARLY", courses.grab(2, early).status());
        long id = courses.publish(1, draft(1, -10000));
        String ticket = courses.grab(2, id).ticket();
        assertEquals("FULL", courses.grab(3, id).status());
        redis.delete(List.of("course:users:" + id, "course:stock:" + id, "course:info:" + id));
        assertEquals("UNAVAILABLE", courses.grab(3, id).status());
        courses.sync(id);
        assertEquals("FULL", courses.grab(3, id).status());
        consumer.poll();
        var old = courseMapper.find(2, ticket);
        assertNotNull(old);
        assertThrows(ResponseStatusException.class, () -> courses.withdraw(3, ticket));
        courses.withdraw(2, ticket);
        courses.withdraw(2, ticket);
        assertEquals("1", redis.opsForValue().get("course:stock:" + id));
        String next = courses.grab(2, id).ticket();
        assertNotEquals(ticket, next);
        courses.consume(old, 1, "0-1");
        consumer.poll();
        courses.consume(old, 1, "0-1");
        assertEquals("CONFIRMED", courses.result(2, next).status());
        assertEquals("CONFIRMED", courses.grab(2, id).status());
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> courses.result(3, next)).getStatusCode().value());
        assertEquals(1, courseMapper.get(id).booked());
        assertEquals("0", redis.opsForValue().get("course:stock:" + id));
        courses.close(1, id);
        assertEquals("CANCELLED", courses.result(2, next).status());
        assertEquals("CANCELLED", courses.grab(3, id).status());
        long pending = courses.publish(1, draft(1, -10000));
        String cancelled = courses.grab(2, pending).ticket();
        courses.close(1, pending);
        consumer.poll();
        assertEquals("CANCELLED", courses.result(2, cancelled).status());
        assertEquals(0, courseMapper.get(pending).booked());
    }
}
