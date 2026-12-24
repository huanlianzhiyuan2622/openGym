package com.opengym.controller;

import com.opengym.config.SessionInterceptor;
import com.opengym.service.AchievementService;
import com.opengym.service.AchievementService.Wall;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/achievements")
public class AchievementController {
    private final AchievementService achievements;

    public AchievementController(AchievementService achievements) {
        this.achievements = achievements;
    }

    /** 查询登录用户的所有成就及解锁进度。 */
    @GetMapping
    public Wall wall(@RequestAttribute(SessionInterceptor.USER_ID) long userId) {
        return achievements.wall(userId, false);
    }

    /** 获取已解锁且尚未展示的成就，读取本身不会消耗提醒。 */
    @GetMapping("/unread")
    public Wall unread(@RequestAttribute(SessionInterceptor.USER_ID) long userId) {
        return achievements.wall(userId, true);
    }

    /** 按成就编码批量确认提醒，忽略未解锁和已读的条目。 */
    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@RequestAttribute(SessionInterceptor.USER_ID) long userId,
                         @RequestBody List<String> codes) {
        if (codes.size() > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        achievements.markRead(userId, codes);
    }
}
