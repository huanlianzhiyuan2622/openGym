package com.opengym.service;

import com.opengym.dto.TrainingPlanRequest;
import com.opengym.dto.TrainingSessionRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.util.MultiValueMap;

/** 定义健身日志、训练计划和日程管理的业务约定。 */
public interface JournalService {
    /** 查询指定日期的打卡、饮食、训练组明细及每日统计。 */
    Map<String, Object> day(long userId, LocalDate day);

    /** 读取健身动作目录，供动作库浏览和训练录入时选择。 */
    List<Map<String, Object>> library();

    /** 查询当前用户的训练计划及其训练日。 */
    Map<String, Object> plans(long uid);

    /** 保存结构化训练计划。未传计划 ID 时新建并启用，传入计划 ID 时编辑已有计划。 */
    void writePlan(long userId, Long existingPlanId, TrainingPlanRequest request);

    /** 按周安排或循环进度计算指定日期的训练内容，并返回完成状态。 */
    Map<String, Object> plannedTraining(long userId, LocalDate date);

    /** 提交当天的计划训练，保存实际训练记录、更新循环进度，并为整场训练登记一次成就事件。 */
    void completePlanDay(
            long userId, long planId, long dayId, LocalDate date, TrainingSessionRequest request);

    /** 查询当前用户指定日期的日程安排。 */
    List<Map<String, Object>> schedule(long uid, LocalDate day);

    /** 从旧版表单保存计划及训练日，可新建或编辑计划。 */
    void savePlan(long uid, MultiValueMap<String, String> p);

    /** 删除当前用户指定的训练计划。 */
    void deletePlan(long uid, String id);

    /** 切换当前用户指定训练计划的启用状态。 */
    void togglePlan(long uid, String id);

    /** 为当前用户在指定日期新增一项日程。 */
    void saveSchedule(long uid, MultiValueMap<String, String> p, String day);

    /** 删除当前用户指定日期的一项日程。 */
    void deleteSchedule(long uid, String id, String day);

    /** 切换当前用户指定日期的一项日程的完成状态。 */
    void toggleSchedule(long uid, String id, String day);

    /** 查询覆盖所选月份及所选周的历史记录，供月历和周视图共用。 */
    Map<String, Object> history(long userId, LocalDate day);

    /** 设置指定日期的打卡状态，并在同一事务登记签到成就事件。 */
    void setChecked(long userId, String day, boolean checked);

    /** 删除指定日期的饮食记录，异步重算未解锁的饮食成就。 */
    void deleteFood(long userId, String day, String id);

    /** 删除指定日期的训练记录，异步重算未解锁的训练成就。 */
    void deleteWorkout(long userId, String day, String id);

    /** 按克数和每百克热量计算热量，保存手动饮食记录并登记饮食成就事件。 */
    void saveFood(long userId, MultiValueMap<String, String> p, String day, String id);

    /** 按动作类型校验并保存训练记录，登记训练成就事件。 */
    void saveTraining(long userId, MultiValueMap<String, String> p, String day, String id);
}
