package com.opengym.service.impl;

import static org.springframework.http.HttpStatus.*;
import com.opengym.dto.TrainingPlanRequest;
import com.opengym.dto.TrainingSessionRequest;
import com.opengym.mapper.JournalMapper;
import com.opengym.service.AchievementEventService;
import com.opengym.service.DailyStatisticsService;
import com.opengym.service.JournalService;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 处理健身日志、训练计划和日程，并协调计划训练的多表写入。 */
@Service
public class JournalServiceImpl implements JournalService {
    private final JournalMapper journalMapper;
    private final AchievementEventService events;
    private final DailyStatisticsService statistics;

    public JournalServiceImpl(
            JournalMapper journalMapper, AchievementEventService events, DailyStatisticsService statistics) {
        this.events = events;
        this.statistics = statistics;
        this.journalMapper = journalMapper;
    }

    private static final List<String> MEALS = List.of("早餐", "午餐", "晚餐", "加餐");

    /** 查询指定日期的打卡、饮食、训练组明细及每日统计。 */
    @Transactional(readOnly = true)
    @Override
    public Map<String, Object> day(long userId, LocalDate day) {
        var result = new LinkedHashMap<>(journalMapper.day(userId, day));
        @SuppressWarnings("unchecked")
        var foods = (List<Map<String, Object>>) result.get("foods");
        result.put("statistics", statistics.summarize(userId, day, (boolean) result.get("checked"), foods));
        return result;
    }

    /** 读取健身动作目录，供动作库浏览和训练录入时选择。 */
    @Override
    public List<Map<String, Object>> library() {
        return journalMapper.library();
    }

    /** 查询当前用户的训练计划及其训练日。 */
    @Override
    public Map<String, Object> plans(long uid) {
        return journalMapper.plans(uid);
    }

    /**
     * 保存结构化训练计划。未传计划 ID 时新建并启用，传入计划 ID 时编辑已有计划。
     * 训练日标签由提交的肌群生成，动作 ID 必须存在于动作库且不能重复。
     */
    @Transactional
    @Override
    public void writePlan(long userId, Long existingPlanId, TrainingPlanRequest request) {
        String name = Objects.toString(request.name(), "").strip();
        String mode = request.mode();
        if (name.isEmpty()
                || name.length() > 80
                || !("cycle".equals(mode) || "weekly".equals(mode))) {
            throw invalid("训练计划");
        }
        if (request.days() == null || request.days().isEmpty()) throw invalid("计划训练日");

        var existingDayIds = new HashSet<Long>();
        String planId;
        if (existingPlanId == null) {
            journalMapper.insertPlan(userId, name, mode, true);
            planId = journalMapper.lastPlanId();
        } else {
            // 锁住当前用户的计划，避免编辑和完成训练同时修改同一份计划。
            if (!journalMapper.lockPlan(userId, existingPlanId))
                throw new ResponseStatusException(NOT_FOUND);
            for (var day : journalMapper.planDays(existingPlanId)) {
                existingDayIds.add(((Number) day.get("id")).longValue());
            }
            journalMapper.editPlan(existingPlanId, name, mode);
            planId = existingPlanId.toString();
        }
        var libraryExerciseIds = new HashSet<Long>();
        for (var exercise : journalMapper.library()) {
            libraryExerciseIds.add(((Number) exercise.get("id")).longValue());
        }
        int daySequence = 0;
        for (var day : request.days()) {
            if (day == null
                    || day.areas() == null
                    || day.areas().isEmpty()
                    || day.exerciseIds() == null
                    || day.exerciseIds().isEmpty()) {
                throw invalid("训练肌群和动作");
            }
            var areas = new LinkedHashSet<>(day.areas());
            var exercises = new LinkedHashSet<>(day.exerciseIds());
            if (areas.stream().anyMatch(area -> area == null || area.isBlank())
                    || exercises.size() != day.exerciseIds().size()
                    || !libraryExerciseIds.containsAll(exercises)) {
                throw invalid("训练肌群和动作");
            }
            String label = String.join("、", areas);
            if (label.length() > 80) throw invalid("训练肌群");
            Integer weekday = "weekly".equals(mode) ? day.weekday() : null;
            if ("weekly".equals(mode) && (weekday == null || weekday < 1 || weekday > 7)) {
                throw invalid("星期");
            }
            var ordered = day.exerciseIds();
            String planDayId;
            // 首个动作存于训练日记录，其余动作按提交顺序写入关联表。
            if (day.id() == null) {
                journalMapper.addPlanDay(planId, label, ordered.get(0).toString(), weekday, daySequence++);
                planDayId = journalMapper.lastPlanId();
            } else {
                if (!existingDayIds.remove(day.id()))
                    throw new ResponseStatusException(CONFLICT, "训练日已更新");
                journalMapper.editPlanDay(day.id(), label, ordered.get(0), weekday, daySequence++);
                planDayId = day.id().toString();
            }
            for (int i = 1; i < ordered.size(); i++)
                journalMapper.addPlanDayExercise(planDayId, ordered.get(i), i);
        }
        // 归档从计划中移除的训练日，保留历史训练记录对它们的引用。
        existingDayIds.forEach(journalMapper::archivePlanDay);
    }

    private record CycleDay(
            Map<String, Object> day,
            boolean completed
    ) {}

    private record Workout(
            String name,
            Double minutes,
            List<TrainingSessionRequest.Set> sets
    ) {}

    /** 根据最近一次完成记录推算循环计划在指定日期应显示的训练日。 */
    private CycleDay cycleDay(Object planId, List<Map<String, Object>> days, LocalDate date) {
        var completions = journalMapper.latestPlanCompletion(planId, date);
        if (!completions.isEmpty()) {
            var last = completions.get(0);
            boolean completed = date.toString().equals(last.get("completed_on").toString());
            for (int i = 0; i < days.size(); i++) {
                if (days.get(i).get("id").equals(last.get("plan_day_id"))) {
                    // 当天继续显示已完成的训练日，之后再推进到下一项，末尾回到第一项。
                    return new CycleDay(days.get(completed ? i : (i + 1) % days.size()), completed);
                }
            }
            // 当天完成的训练日已被归档时，仍从历史训练日中取回它供当天展示。
            if (completed)
                return new CycleDay(journalMapper.completedPlanDay(last.get("plan_day_id")), true);
        }
        return new CycleDay(days.get(0), false);
    }

    /** 按周安排或循环进度计算指定日期的训练内容，并返回完成状态。 */
    @Transactional(readOnly = true)
    @Override
    public Map<String, Object> plannedTraining(long userId, LocalDate date) {
        var plans = journalMapper.activePlans(userId);
        var scheduled = new ArrayList<Map<String, Object>>();
        for (var plan : plans) {
            var days = journalMapper.planDays(plan.get("id"));
            if (days.isEmpty()) continue;
            var completedDays = journalMapper.completedTrainingDays(plan.get("id"), date);
            if ("cycle".equals(plan.get("mode"))) {
                var current = cycleDay(plan.get("id"), days, date);
                boolean completed =
                        current.completed() || completedDays.contains(current.day().get("id"));
                current.day().put("completed", completed);
                plan.put("days", List.of(current.day()));
                plan.put("completed", completed);
            } else {
                var matches = weeklyDays(days, date);
                if (matches.isEmpty()) continue;
                matches.forEach(day -> day.put("completed", completedDays.contains(day.get("id"))));
                plan.put("days", matches);
            }
            scheduled.add(plan);
        }
        return Map.of(
                "plans",
                scheduled,
                "hasPlans",
                !plans.isEmpty() || journalMapper.hasPlans(userId),
                "canComplete",
                date.equals(LocalDate.now()));
    }

    /** 按日期对应的星期筛选每周固定安排。 */
    private List<Map<String, Object>> weeklyDays(List<Map<String, Object>> days, LocalDate date) {
        int weekday = date.getDayOfWeek().getValue();
        return days.stream()
                .filter(
                        day ->
                                day.get("weekday") instanceof Number number
                                        && number.intValue() == weekday)
                .toList();
    }

    /** 提交当天的计划训练，保存实际训练记录、更新循环进度，并为整场训练登记一次成就事件。 */
    @Transactional
    @Override
    public void completePlanDay(
            long userId, long planId, long dayId, LocalDate date, TrainingSessionRequest request) {
        // 锁定当前用户已启用的计划，让重复提交检查与写入串行执行。
        var plans = journalMapper.lockActivePlan(userId, planId);
        if (plans.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        // 已完成的同日同项提交直接返回，避免重试时重复写入训练记录。
        if (journalMapper.completedTrainingDays(planId, date).contains(dayId)) return;
        if (!date.equals(LocalDate.now())) throw new ResponseStatusException(CONFLICT, "只能完成当天训练");
        var plan = plans.get(0);
        var days = journalMapper.planDays(planId);
        boolean cycle = "cycle".equals(plan.get("mode"));
        if (days.isEmpty()) throw new ResponseStatusException(CONFLICT, "训练计划已更新");
        if (cycle) {
            var current = cycleDay(planId, days, date);
            if (current.completed()) throw new ResponseStatusException(CONFLICT, "本训练日已完成");
            days = List.of(current.day());
        } else {
            days = weeklyDays(days, date);
        }
        var current =
                days.stream()
                        .filter(day -> day.get("id").equals(dayId))
                        .findFirst()
                        .orElseThrow(() -> new ResponseStatusException(CONFLICT, "训练计划已更新"));
        // 用提交时的计划信息和动作顺序识别已过期的训练表单。
        var exercises = planExercises(current);
        if (!Objects.equals(plan.get("name"), request.planName())
                || !Objects.equals(plan.get("mode"), request.mode())
                || !Objects.equals(current.get("label"), request.dayLabel())
                || request.exercises() == null
                || !exercises.stream()
                        .map(exercise -> exercise.get("id"))
                        .toList()
                        .equals(
                                request.exercises().stream()
                                        .map(log -> log == null ? null : log.exerciseId())
                                        .toList())) {
            throw new ResponseStatusException(CONFLICT, "训练计划已更新");
        }
        var workouts = new ArrayList<Workout>();
        for (int i = 0; i < exercises.size(); i++) {
            var log = request.exercises().get(i);
            if (!log.skipped()) workouts.add(workout(exercises.get(i), log.minutes(), log.sets()));
        }
        if (workouts.isEmpty()) throw invalid("实际训练动作");

        // 在同一事务内保存会话、实际训练记录及其关联，再按计划模式更新进度。
        long sessionId =
                journalMapper.insertTrainingSession(
                        planId, dayId, date, request.planName(), request.dayLabel());
        for (var workout : workouts) {
            String workoutId = saveWorkout(userId, date.toString(), null, workout);
            journalMapper.linkSessionWorkout(sessionId, workoutId);
        }
        if (cycle) journalMapper.completePlanDay(planId, dayId, date);
        events.workout(userId, date.toString());
    }

    /** 取出训练日查询结果中已组装好的动作列表。 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> planExercises(Map<String, Object> planDay) {
        return (List<Map<String, Object>>) planDay.get("exercises");
    }

    /** 查询当前用户指定日期的日程安排。 */
    @Override
    public List<Map<String, Object>> schedule(long uid, LocalDate day) {
        return journalMapper.schedule(uid, day.toString());
    }

    /** 从旧版表单保存计划及训练日，可新建或编辑计划。 */
    @Transactional
    @Override
    public void savePlan(long uid, MultiValueMap<String, String> p) {
        String id = p.getFirst("id");
        String name = Objects.toString(p.getFirst("name"), "").strip();
        String mode = p.getFirst("mode");
        if (name.isEmpty() || name.length() > 80 || !("cycle".equals(mode) || "weekly".equals(mode))) {
            throw invalid("训练计划");
        }

        boolean active = "1".equals(p.getFirst("active"));
        if (id == null || id.isBlank()) {
            journalMapper.insertPlan(uid, name, mode, active);
            id = journalMapper.lastPlanId();
        } else {
            if (journalMapper.updatePlan(uid, id, name, mode, active) == 0) {
                throw new ResponseStatusException(NOT_FOUND);
            }
            journalMapper.deletePlanDays(id);
        }

        // 旧版表单通过相同的下标关联训练日、动作和星期。
        var labels = p.get("label");
        var exercises = p.get("exercise");
        var weekdays = p.get("weekday");
        if (labels == null || exercises == null || labels.size() != exercises.size()) {
            throw invalid("计划训练日");
        }

        int seq = 0;
        for (int i = 0; i < labels.size(); i++) {
            String label = labels.get(i).strip();
            String exercise = exercises.get(i);
            if (label.isEmpty() || label.length() > 80 || journalMapper.findExercise(exercise).isEmpty()) {
                throw invalid("计划训练日");
            }

            Integer weekday = null;
            if ("weekly".equals(mode)) {
                try {
                    weekday = Integer.valueOf(weekdays.get(i));
                } catch (Exception e) {
                    throw invalid("星期");
                }
                if (weekday < 1 || weekday > 7) throw invalid("星期");
            }
            journalMapper.addPlanDay(id, label, exercise, weekday, seq++);
        }
    }

    /** 删除当前用户指定的训练计划。 */
    @Override
    public void deletePlan(long uid, String id) {
        journalMapper.deletePlan(uid, id);
    }

    /** 切换当前用户指定训练计划的启用状态。 */
    @Override
    public void togglePlan(long uid, String id) {
        journalMapper.togglePlan(uid, id);
    }

    /** 为当前用户在指定日期新增一项日程。 */
    @Override
    public void saveSchedule(long uid, MultiValueMap<String, String> p, String day) {
        String title = Objects.toString(p.getFirst("title"), "").strip();
        if (title.isEmpty() || title.length() > 120) throw invalid("安排内容");
        journalMapper.insertSchedule(uid, day, title);
    }

    /** 删除当前用户指定日期的一项日程。 */
    @Override
    public void deleteSchedule(long uid, String id, String day) {
        journalMapper.deleteSchedule(uid, day, id);
    }

    /** 切换当前用户指定日期的一项日程的完成状态。 */
    @Override
    public void toggleSchedule(long uid, String id, String day) {
        journalMapper.toggleSchedule(uid, day, id);
    }

    /** 查询覆盖所选月份及所选周的历史记录，供月历和周视图共用。 */
    @Override
    public Map<String, Object> history(long userId, LocalDate day) {
        // 月历和周视图共用查询结果，所选周跨月时也要覆盖完整一周。
        LocalDate first = day.withDayOfMonth(1);
        LocalDate monday = day.minusDays(day.getDayOfWeek().getValue() - 1);
        String start = Collections.min(List.of(first, monday)).toString();
        String end =
                Collections.max(List.of(first.plusMonths(1).minusDays(1), monday.plusDays(6)))
                        .toString();
        return journalMapper.history(userId, start, end);
    }

    /** 设置指定日期的打卡状态，并在同一事务登记签到成就事件。 */
    @Transactional
    @Override
    public void setChecked(long userId, String day, boolean checked) {
        journalMapper.setChecked(userId, day, checked);
        events.checkin(userId, day);
    }

    /** 删除指定日期的饮食记录，异步重算未解锁的饮食成就。 */
    @Transactional
    @Override
    public void deleteFood(long userId, String day, String id) {
        journalMapper.deleteFood(userId, day, id);
        events.food(userId, day);
    }

    /** 删除指定日期的训练记录，异步重算未解锁的训练成就。 */
    @Transactional
    @Override
    public void deleteWorkout(long userId, String day, String id) {
        journalMapper.deleteWorkout(userId, day, id);
        events.workout(userId, day);
    }

    /** 构造包含待检查字段的 HTTP 400 错误。 */
    private static ResponseStatusException invalid(String field) {
        return new ResponseStatusException(BAD_REQUEST, "请检查" + field);
    }

    /** 解析表单数字，仅接受有效范围内的有限值。 */
    private static double number(String raw, String field) {
        try {
            double value = Double.parseDouble(raw == null ? "" : raw);
            if (Double.isFinite(value) && value >= 0 && value <= 1000000) return value;
        } catch (NumberFormatException ignored) {
        }
        throw invalid(field);
    }

    /** 判断数值是否存在且处于允许的范围内。 */
    private static boolean validNumber(Double value) {
        return value != null && Double.isFinite(value) && value >= 0 && value <= 1000000;
    }

    /** 按克数和每百克热量计算热量，保存手动饮食记录并登记饮食成就事件。 */
    @Transactional
    @Override
    public void saveFood(long userId, MultiValueMap<String, String> p, String day, String id) {
        String name = Objects.toString(p.getFirst("name"), "").strip();
        String meal = p.getFirst("meal");
        String portion = Objects.toString(p.getFirst("portion"), "");
        if (name.isEmpty() || name.length() > 100 || meal == null || !MEALS.contains(meal))
            throw invalid("食物或餐次");
        double grams = number(p.getFirst("grams"), "克数");
        if (grams <= 0) throw invalid("克数");
        double density = number(p.getFirst("density"), "每百克热量");
        double kcal = Math.round(grams * density * 10) / 1000.0;
        if (id == null || id.isBlank())
            journalMapper.insertFood(userId, meal, name, portion, grams, density, kcal, day);
        else if (journalMapper.updateFood(userId, meal, name, portion, grams, density, kcal, day, id) == 0)
            throw new ResponseStatusException(NOT_FOUND);
        // 手动编辑后解除原食物目录关联，记录使用本次提交的食物和热量数据。
        else journalMapper.unlinkCatalog(id);
        events.food(userId, day);
    }

    /** 按动作类型校验并保存训练记录，登记训练成就事件。 */
    @Transactional
    @Override
    public void saveTraining(long userId, MultiValueMap<String, String> p, String day, String id) {
        var exercises = journalMapper.findExercise(p.getFirst("exercise"));
        if (exercises.isEmpty()) throw invalid("动作");
        var exercise = exercises.get(0);
        Double minutes = null;
        var sets = new ArrayList<TrainingSessionRequest.Set>();
        if (timed(exercise)) {
            minutes = number(p.getFirst("minutes"), "时长");
        } else {
            var reps = p.get("reps");
            var weights = p.get("kg");
            if (reps == null || weights == null || reps.size() != weights.size())
                throw invalid("训练组数");
            for (int i = 0; i < reps.size(); i++) {
                double count = number(reps.get(i), "次数");
                Double kg = weights.get(i).isBlank() ? null : number(weights.get(i), "重量");
                sets.add(new TrainingSessionRequest.Set(count, kg));
            }
        }
        saveWorkout(userId, day, id, workout(exercise, minutes, sets));
        events.workout(userId, day);
    }

    /** 判断动作是否按时长记录，有氧和等长动作采用此方式。 */
    private static boolean timed(Map<String, Object> exercise) {
        return "有氧".equals(exercise.get("kind")) || "等长".equals(exercise.get("kind"));
    }

    /** 按动作类型校验时长或训练组，并整理为统一的待保存数据。 */
    private static Workout workout(
            Map<String, Object> exercise, Double minutes, List<TrainingSessionRequest.Set> sets) {
        String name = (String) exercise.get("name");
        if (timed(exercise)) {
            if (!validNumber(minutes) || minutes <= 0) throw invalid("时长");
            if (sets != null && !sets.isEmpty()) throw invalid("计时动作的训练组数");
            return new Workout(name, minutes, List.of());
        }
        if (minutes != null) throw invalid("力量动作的时长");
        if (sets == null || sets.isEmpty()) throw invalid("训练组数");
        for (var set : sets) {
            if (set == null
                    || !validNumber(set.reps())
                    || set.reps() < 1
                    || set.reps() > 100000
                    || set.reps() != Math.floor(set.reps())) throw invalid("次数");
            if (set.kg() != null && !validNumber(set.kg())) throw invalid("重量");
        }
        return new Workout(name, null, sets);
    }

    /** 保存单个动作的训练记录及训练组，编辑时用本次提交的组替换旧组。 */
    private String saveWorkout(long userId, String day, String id, Workout workout) {
        if (id == null || id.isBlank()) {
            journalMapper.insertWorkout(userId, day, workout.name(), workout.minutes());
            id = journalMapper.lastWorkoutId();
        } else {
            if (journalMapper.updateWorkout(userId, workout.name(), workout.minutes(), day, id) == 0)
                throw new ResponseStatusException(NOT_FOUND);
            // 按本次提交重建训练组，避免保留已删除或顺序已变动的旧组。
            journalMapper.deleteSets(id);
        }
        for (int i = 0; i < workout.sets().size(); i++) {
            var set = workout.sets().get(i);
            journalMapper.insertSet(id, i, set.reps().intValue(), set.kg());
        }
        return id;
    }
}
