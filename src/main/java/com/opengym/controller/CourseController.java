package com.opengym.controller;

import static com.opengym.config.SessionInterceptor.USER_ID;

import com.opengym.service.CourseService;
import com.opengym.service.CourseService.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class CourseController {
    private final CourseService courseService;

    public CourseController(CourseService courseService) {
        this.courseService = courseService;
    }

    /** 查询可见团课、服务器时间及本人管理权限。 */
    @GetMapping("/courses")
    public Board list(@RequestAttribute(USER_ID) long user) {
        return courseService.list(user);
    }

    /** 以当前登录账号预占名额，返回可轮询的编号或拒绝原因。 */
    @PostMapping("/courses/{id}/grab")
    public Result grab(@RequestAttribute(USER_ID) long user, @PathVariable long id) {
        return courseService.grab(user, id);
    }

    /** 仅允许查询本人抢课结果。 */
    @GetMapping("/course-bookings/{ticket}")
    public Result result(@RequestAttribute(USER_ID) long user, @PathVariable String ticket) {
        return courseService.result(user, ticket);
    }

    /** 查询本人的预约及历史状态。 */
    @GetMapping("/course-bookings/mine")
    public List<Card> mine(@RequestAttribute(USER_ID) long user) {
        return courseService.mine(user);
    }

    /** 开课前退掉本人已确认的预约。 */
    @PostMapping("/course-bookings/{ticket}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@RequestAttribute(USER_ID) long user, @PathVariable String ticket) {
        courseService.withdraw(user, ticket);
    }

    /** 管理员发布场次，时间字段均为 Unix 毫秒。 */
    @PostMapping("/admin/courses")
    @ResponseStatus(HttpStatus.CREATED)
    public long publish(@RequestAttribute(USER_ID) long user, @RequestBody Draft draft) {
        return courseService.publish(user, draft);
    }

    /** 管理员取消尚未开始的场次及有效预约。 */
    @PostMapping("/admin/courses/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void close(@RequestAttribute(USER_ID) long user, @PathVariable long id) {
        courseService.close(user, id);
    }
}
