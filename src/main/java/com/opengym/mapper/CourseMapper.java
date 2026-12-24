package com.opengym.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CourseMapper {
    record Session(
            long id,
            String name,
            String coach,
            String location,
            int capacity,
            int booked,
            long opens,
            long starts,
            long ends,
            boolean cancelled,
            long version
    ) {}

    record Booking(
            long courseId,
            long userId,
            String ticket,
            String status,
            long bookedAt
    ) {}

    String FIELDS = "SELECT course_id, user_id, ticket, status, booked_at FROM course_booking ";

    @Insert("""
            INSERT INTO course_session(name, coach, location, capacity, opens, starts, ends)
            VALUES(#{name}, #{coach}, #{location}, #{capacity}, #{opens}, #{starts}, #{ends})
            """)
    void publish(Session session);

    @Select("SELECT LAST_INSERT_ID()")
    long publishedId();

    @Select("SELECT * FROM course_session WHERE ends > #{now} ORDER BY starts, id")
    List<Session> upcoming(long now);

    @Select("SELECT * FROM course_session WHERE id = #{id}")
    Session get(long id);

    @Select("SELECT * FROM course_session WHERE id = #{id} FOR UPDATE")
    Session lock(long id);

    @Select(FIELDS + "WHERE course_id = #{id}")
    List<Booking> roster(long id);

    record History(
            long id,
            String name,
            String coach,
            String location,
            int capacity,
            int booked,
            long opens,
            long starts,
            long ends,
            boolean cancelled,
            long version,
            String ticket,
            String status
    ) {
        public Session course() {
            return new Session(id, name, coach, location, capacity, booked, opens, starts, ends, cancelled, version);
        }
    }

    @Select("""
            SELECT c.id, c.name, c.coach, c.location, c.capacity, c.booked, c.opens, c.starts,
                   c.ends, c.cancelled, c.version, b.ticket, b.status
            FROM course_booking b JOIN course_session c ON c.id = b.course_id
            WHERE b.user_id = #{user} ORDER BY b.booked_at DESC
            """)
    List<History> mine(long user);

    @Select(FIELDS + "WHERE ticket = #{ticket} AND user_id = #{user}")
    Booking find(long user, String ticket);

    @Select(FIELDS + "WHERE course_id = #{id} AND user_id = #{user}")
    Booking current(long id, long user);

    @Update("""
            UPDATE course_session SET booked = booked + 1
            WHERE id = #{id} AND version = #{version} AND cancelled = FALSE AND booked < capacity
            """)
    int reserve(long id, long version);

    @Insert("""
            INSERT INTO course_booking(course_id, user_id, ticket, status, booked_at)
            VALUES(#{courseId}, #{userId}, #{ticket}, 'CONFIRMED', #{bookedAt})
            ON DUPLICATE KEY UPDATE ticket = #{ticket}, status = 'CONFIRMED',
                booked_at = #{bookedAt}, cancelled_at = NULL
            """)
    void confirm(Booking booking);

    @Update("UPDATE course_session SET booked = booked - 1 WHERE id = #{id} AND booked > 0")
    int release(long id);

    @Update("""
            UPDATE course_booking SET status = 'WITHDRAWN', cancelled_at = #{now}
            WHERE ticket = #{ticket} AND status = 'CONFIRMED'
            """)
    int withdraw(String ticket, long now);

    @Update("UPDATE course_session SET cancelled = TRUE, booked = 0, version = version + 1 WHERE id = #{id}")
    void close(long id);

    @Update("""
            UPDATE course_booking SET status = 'CANCELLED', cancelled_at = #{now}
            WHERE course_id = #{id} AND status = 'CONFIRMED'
            """)
    void invalidate(long id, long now);
}
