package com.opengym.course;

import com.opengym.mapper.CourseMapper.Booking;
import com.opengym.mapper.CourseMapper.Session;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

@Component
public class CourseQueue {
    public static final String STREAM = "stream:course:booking";
    public static final String GROUP = "course-group";
    private static final DefaultRedisScript<String> GRAB = script("grab", String.class);
    private static final DefaultRedisScript<Long> SYNC = script("sync", Long.class);
    private static final DefaultRedisScript<Long> FINISH = script("finish", Long.class);
    private final StringRedisTemplate redis;

    public CourseQueue(StringRedisTemplate redis) {
        this.redis = redis;
    }

    private static <T> DefaultRedisScript<T> script(String name, Class<T> type) {
        var script = new DefaultRedisScript<T>();
        script.setLocation(new ClassPathResource("course/" + name + ".lua"));
        script.setResultType(type);
        return script;
    }

    private List<String> keys(long id) {
        return List.of("course:info:" + id, "course:stock:" + id, "course:users:" + id, STREAM);
    }

    public String grab(long id, long user) {
        String ticket = UUID.randomUUID().toString();
        var keys = new ArrayList<>(keys(id));
        keys.add("course:result:" + ticket);
        return redis.execute(GRAB, keys, String.valueOf(id), String.valueOf(user), ticket);
    }

    public void sync(Session course, List<Booking> roster) {
        var args = new ArrayList<>(List.of(String.valueOf(course.id()), String.valueOf(course.capacity()),
                String.valueOf(course.opens()), String.valueOf(course.starts()), String.valueOf(course.version()),
                course.cancelled() ? "1" : "0", String.valueOf(course.ends() + 86400000L)));
        for (Booking booking : roster) {
            args.add(String.valueOf(booking.userId()));
            args.add(booking.ticket());
            args.add(booking.status());
        }
        redis.execute(SYNC, keys(course.id()), args.toArray());
    }

    public void finish(Booking booking, String status, String messageId) {
        long id = booking.courseId();
        redis.execute(FINISH, List.of("course:users:" + id, "course:stock:" + id,
                        "course:result:" + booking.ticket(), STREAM),
                String.valueOf(booking.userId()), String.valueOf(id), booking.ticket(), status, GROUP, messageId);
    }

    public String result(String ticket) {
        return redis.opsForValue().get("course:result:" + ticket);
    }

    public String seat(long id, long user) {
        return redis.<String, String>opsForHash().get("course:users:" + id, String.valueOf(user));
    }

    public String holder(long id, long user) {
        String value = seat(id, user);
        return value == null ? null : value.substring(0, 36);
    }

    public boolean ready(long id) {
        return redis.opsForHash().hasKey("course:users:" + id, "_");
    }

    public int remaining(long id) {
        String value = redis.opsForValue().get("course:stock:" + id);
        return value == null ? -1 : Integer.parseInt(value);
    }
}
