package com.opengym.service;

import com.opengym.mapper.CourseMapper.Booking;
import com.opengym.mapper.CourseMapper.Session;
import java.util.List;

public interface CourseService {
    record Draft(
            String name,
            String coach,
            String location,
            int capacity,
            long opens,
            long starts,
            long ends
    ) {}

    record Result(
            String ticket,
            String status
    ) {}

    record Card(
            Session course,
            int remaining,
            Result booking
    ) {}

    record Board(
            boolean admin,
            long now,
            List<Card> courses
    ) {}

    /** 列出未结束场次、实时余量和本人占位状态。 */
    Board list(long user);

    /** 查询本人当前和历史预约，包含退课和停课记录。 */
    List<Card> mine(long user);

    /** 仅管理员可发布时序有效、尚未开课的场次，并预热库存。 */
    long publish(long user, Draft draft);

    /** 由 Redis 校验开抢时间和名额，返回预占编号或拒绝原因。 */
    Result grab(long user, long id);

    /** 核对预约归属，以数据库为准返回最终结果。 */
    Result result(long user, String ticket);

    /** 开课前撤销本人已确认的预约，仅归还一次名额。 */
    void withdraw(long user, String ticket);

    /** 管理员取消未开课场次，同时使旧版本预约失效。 */
    void close(long user, long id);

    /** 幂等处理预占消息，数据库提交后才能确认消息。 */
    void consume(Booking request, long version, String messageId);

    /** 按数据库和未完成消息修复指定场次的缓存。 */
    void sync(long id);
}
