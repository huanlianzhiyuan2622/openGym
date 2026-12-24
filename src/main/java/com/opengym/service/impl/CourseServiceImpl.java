package com.opengym.service.impl;

import com.opengym.course.CourseQueue;
import com.opengym.mapper.CourseMapper;
import com.opengym.mapper.CourseMapper.Booking;
import com.opengym.mapper.CourseMapper.Session;
import com.opengym.service.CourseService;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CourseServiceImpl implements CourseService {
    private static final Logger log = LoggerFactory.getLogger(CourseServiceImpl.class);
    private final CourseMapper courseMapper;
    private final CourseQueue queue;
    private final TransactionTemplate transactions;
    private final Set<Long> admins;

    public CourseServiceImpl(CourseMapper courseMapper, CourseQueue queue, TransactionTemplate transactions,
                             @Value("${opengym.course.admin-user-ids:}") Set<Long> admins) {
        this.courseMapper = courseMapper;
        this.queue = queue;
        this.transactions = transactions;
        this.admins = admins;
    }

    /** 未配置管理员时默认禁止发布和停课。 */
    private void requireAdmin(long user) {
        if (!admins.contains(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }

    /** 统一先锁场次，再改预约，避免退课、停课和落库互相覆盖。 */
    private Session lock(long id) {
        Session course = courseMapper.lock(id);
        if (course == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return course;
    }

    /** 列表展示 Redis 预占后的余量，负数表示库存尚未就绪。 */
    @Override
    public Board list(long user) {
        long now = System.currentTimeMillis();
        List<Card> cards = new ArrayList<>();
        for (Session course : courseMapper.upcoming(now)) {
            String value = queue.seat(course.id(), user);
            Result booking = value == null ? null : seatResult(value);
            cards.add(new Card(course, queue.remaining(course.id()), booking));
        }
        return new Board(admins.contains(user), now, cards);
    }

    /** 同一场次仅保留最近一次预约，重抢时覆盖已退记录。 */
    @Override
    public List<Card> mine(long user) {
        List<Card> cards = new ArrayList<>();
        for (var booking : courseMapper.mine(user)) {
            Session course = booking.course();
            cards.add(new Card(course, course.capacity() - course.booked(),
                    new Result(booking.ticket(), booking.status())));
        }
        return cards;
    }

    /** 只有入库成功才会去掉消息编号后缀，列表与重复点击无需额外查询数据库。 */
    private Result seatResult(String value) {
        int separator = value.indexOf(':');
        return separator < 0 ? new Result(value, "CONFIRMED") : new Result(value.substring(0, separator), "PENDING");
    }

    /** 管理员可以发布立即开抢的场次，上课时间必须在未来。 */
    @Override
    public long publish(long user, Draft draft) {
        requireAdmin(user);
        if (draft.capacity() < 1 || draft.opens() <= 0 || draft.opens() >= draft.starts()
                || draft.starts() <= System.currentTimeMillis() || draft.ends() <= draft.starts()
                || draft.ends() > 253402300799999L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Session course = new Session(0, field(draft.name(), 80), field(draft.coach(), 80),
                field(draft.location(), 120), draft.capacity(), 0, draft.opens(), draft.starts(),
                draft.ends(), false, 1);
        long id = transactions.execute(tx -> {
            courseMapper.publish(course);
            return courseMapper.publishedId();
        });
        refresh(id);
        return id;
    }

    /** 必填字段去除首尾空白后校验数据库长度限制。 */
    private String field(String value, int limit) {
        if (value == null || value.isBlank() || value.strip().length() > limit) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return value.strip();
    }

    /** 抢课请求只访问 Redis，重复请求复用同一编号。 */
    @Override
    public Result grab(long user, long id) {
        try {
            String reply = queue.grab(id, user);
            return reply.length() >= 36 ? seatResult(reply) : new Result(null, reply);
        } catch (DataAccessException unavailable) {
            // 超时不等于库存未扣，客户端重新查询占位即可。
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "抢课服务暂不可用");
        }
    }

    /** 数据库已提交的状态优先，缓存只提供本人尚未写入数据库的结果。 */
    @Override
    public Result result(long user, String ticket) {
        Booking booking = courseMapper.find(user, ticket);
        if (booking != null) return new Result(ticket, booking.status());
        String cached = queue.result(ticket);
        if (cached == null || !cached.startsWith(user + ":")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String[] parts = cached.split(":");
        long id = Long.parseLong(parts[1]);
        if (!"PENDING".equals(parts[2]) || !ticket.equals(queue.holder(id, user))) {
            // 首次查询与消费者提交之间可能发生状态切换。
            booking = courseMapper.find(user, ticket);
            if (booking != null) return new Result(ticket, booking.status());
            return new Result(ticket, courseMapper.get(id).cancelled() ? "CANCELLED" : "FAILED");
        }
        return new Result(ticket, "PENDING");
    }

    /** 先提交退课，再按原编号释放占位，防止数据库回滚造成多放名额。 */
    @Override
    public void withdraw(long user, String ticket) {
        Booking booking = courseMapper.find(user, ticket);
        if (booking == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        transactions.executeWithoutResult(tx -> {
            Session course = lock(booking.courseId());
            if (course.cancelled() || course.starts() <= System.currentTimeMillis()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            if (courseMapper.withdraw(ticket, System.currentTimeMillis()) == 1
                    && courseMapper.release(course.id()) != 1) {
                throw new IllegalStateException("场次人数与预约记录不一致");
            }
        });
        try {
            queue.finish(booking, "WITHDRAWN", "");
        } catch (DataAccessException error) {
            log.warn("退课已提交，等待定时归还名额 {}", ticket, error);
        }
    }

    /** 取消时递增版本；已经排队的旧消息即使延迟到达也无法生效。 */
    @Override
    public void close(long user, long id) {
        requireAdmin(user);
        transactions.executeWithoutResult(tx -> {
            Session course = lock(id);
            if (course.cancelled()) return;
            long now = System.currentTimeMillis();
            if (now >= course.starts()) throw new ResponseStatusException(HttpStatus.CONFLICT);
            courseMapper.close(id);
            courseMapper.invalidate(id, now);
        });
        refresh(id);
    }

    /** 消费成功、重复投递或明确拒绝后再确认；异常则保留待认领消息。 */
    @Override
    public void consume(Booking request, long version, String messageId) {
        String status = transactions.execute(tx -> confirm(request, version));
        queue.finish(request, status, messageId);
    }

    /** 用入队时间判定资格，避免排队期间到达开课时间误伤已抢到的用户。 */
    private String confirm(Booking request, long version) {
        Session course = lock(request.courseId());
        if (course.cancelled() || course.version() != version) return "CANCELLED";
        Booking previous = courseMapper.current(course.id(), request.userId());
        if (previous != null) {
            if (previous.ticket().equals(request.ticket())) return previous.status();
            if ("CONFIRMED".equals(previous.status())) return "FAILED";
        }
        if (request.bookedAt() < course.opens() || request.bookedAt() >= course.starts()) return "FAILED";
        if (!queue.ready(course.id())) {
            queue.sync(course, courseMapper.roster(course.id()));
        }
        if (!request.ticket().equals(queue.holder(course.id(), request.userId()))) return "FAILED";
        if (courseMapper.reserve(course.id(), version) != 1) return "FAILED";
        courseMapper.confirm(request);
        return "CONFIRMED";
    }

    /** 行锁保证重建使用的名单不会被并发提交改写。 */
    @Override
    public void sync(long id) {
        transactions.executeWithoutResult(tx -> queue.sync(lock(id), courseMapper.roster(id)));
    }

    /** 发布和取消已经提交，缓存失败由定时任务补偿，避免用户重发创建请求。 */
    private void refresh(long id) {
        try {
            sync(id);
        } catch (DataAccessException error) {
            log.warn("等待重建场次缓存 {}", id, error);
        }
    }
}
