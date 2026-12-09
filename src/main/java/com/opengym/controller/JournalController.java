package com.opengym.controller;

import static org.springframework.http.HttpStatus.*;
import com.opengym.config.SessionInterceptor;
import com.opengym.dto.TrainingPlanRequest;
import com.opengym.dto.TrainingSessionRequest;
import com.opengym.service.JournalService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** 提供日志页面入口，以及打卡、饮食、训练、训练计划和日程接口。 */
@Controller
public class JournalController {
    private final JournalService service;

    public JournalController(JournalService service) {
        this.service = service;
    }

    /** 将应用内页面路由转发到统一前端入口，支持直接打开这些地址。 */
    @GetMapping({
        "/history",
        "/library",
        "/food",
        "/training",
        "/records",
        "/plans",
        "/profile",
        "/home"
    })
    String screen() {
        return "forward:/index.html";
    }

    /** 查询指定日期的打卡、饮食和训练记录，训练记录包含各组明细。 */
    @GetMapping("/api/day")
    @ResponseBody
    Map<String, Object> day(
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @RequestParam LocalDate day) {
        return service.day(userId, day);
    }

    /** 读取健身动作目录，供动作库浏览和训练录入时选择。 */
    @GetMapping("/api/library")
    @ResponseBody
    List<Map<String, Object>> library() {
        return service.library();
    }

    /** 查询当前用户的训练计划及其训练日。 */
    @GetMapping("/api/plans")
    @ResponseBody
    Map<String, Object> plans(@RequestAttribute(SessionInterceptor.USER_ID) long userId) {
        return service.plans(userId);
    }

    /** 为当前用户创建一份训练计划。 */
    @PostMapping("/api/plans")
    @ResponseStatus(NO_CONTENT)
    void createPlan(
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @RequestBody TrainingPlanRequest request) {
        service.writePlan(userId, null, request);
    }

    /** 修改当前用户指定的训练计划及其训练日。 */
    @PutMapping("/api/plans/{planId}")
    @ResponseStatus(NO_CONTENT)
    void editPlan(
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @PathVariable long planId,
            @RequestBody TrainingPlanRequest request) {
        service.writePlan(userId, planId, request);
    }

    /** 按周安排或循环进度计算指定日期的训练内容，并返回完成状态。 */
    @GetMapping("/api/planned-training")
    @ResponseBody
    Map<String, Object> plannedTraining(
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @RequestParam LocalDate day) {
        return service.plannedTraining(userId, day);
    }

    /** 提交当天的计划训练，保存实际训练记录，并更新循环计划进度。 */
    @PostMapping(path = "/api/plans/{planId}/complete", consumes = "application/json")
    @ResponseStatus(NO_CONTENT)
    void completePlanDay(
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @PathVariable long planId,
            @RequestParam LocalDate day,
            @RequestParam long dayId,
            @RequestBody TrainingSessionRequest request) {
        service.completePlanDay(userId, planId, dayId, day, request);
    }

    /** 查询当前用户指定日期的日程安排。 */
    @GetMapping("/api/schedule")
    @ResponseBody
    List<Map<String, Object>> schedule(
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @RequestParam LocalDate day) {
        return service.schedule(userId, day);
    }

    /** 查询覆盖所选月份及所选周的历史记录，供月历和周视图共用。 */
    @GetMapping("/api/history")
    @ResponseBody
    Map<String, Object> history(
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @RequestParam LocalDate day) {
        return service.history(userId, day);
    }

    /** 分发旧版表单的打卡、饮食、训练、计划和日程操作，完成后返回指定日期的页面。 */
    @PostMapping({
        "/check",
        "/food/save",
        "/food/delete",
        "/training/save",
        "/training/delete",
        "/plans/save",
        "/plans/delete",
        "/plans/toggle",
        "/schedule/save",
        "/schedule/delete",
        "/schedule/toggle"
    })
    String write(
            HttpServletRequest request,
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @RequestParam LocalDate day,
            @RequestParam MultiValueMap<String, String> p) {
        String d = day.toString();
        String id = p.getFirst("id");
        switch (request.getServletPath()) {
            case "/check" -> service.setChecked(userId, d, "1".equals(p.getFirst("value")));
            case "/food/delete" -> service.deleteFood(userId, d, id);
            case "/training/delete" -> service.deleteWorkout(userId, d, id);
            case "/food/save" -> service.saveFood(userId, p, d, id);
            case "/training/save" -> service.saveTraining(userId, p, d, id);
            case "/plans/save" -> service.savePlan(userId, p);
            case "/plans/delete" -> service.deletePlan(userId, id);
            case "/plans/toggle" -> service.togglePlan(userId, id);
            case "/schedule/save" -> service.saveSchedule(userId, p, d);
            case "/schedule/delete" -> service.deleteSchedule(userId, id, d);
            case "/schedule/toggle" -> service.toggleSchedule(userId, id, d);
            default -> throw new ResponseStatusException(NOT_FOUND);
        }
        // 表单完成后保留用户选中的日期，并按来源页面跳转。
        String back = p.getFirst("back");
        return "redirect:" + (back == null ? "/?day=" + d : "/" + back + "?day=" + d);
    }
}
