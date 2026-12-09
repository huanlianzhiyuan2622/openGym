package com.opengym.mapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface JournalMapper {
    /** 加载用户指定日期的日志，包括打卡状态、饮食记录、训练记录及各组训练数据。 */
    default Map<String, Object> day(long userId, LocalDate day) {
        String date = day.toString();
        var workouts = dailyWorkouts(userId, date);
        for (var row : workouts) {
            row.put("sets", workoutSets(row.get("id")));
        }
        return Map.of(
                "checked", checkinCount(userId, date) > 0,
                "foods", dailyFoods(userId, date),
                "workouts", workouts);
    }

    /** 查询完整动作库，供记录训练和编排训练计划时选择。 */
    @Select("SELECT * FROM exercises ORDER BY id")
    List<Map<String, Object>> library();

    /** 汇总指定日期范围内的打卡日期、训练日期和每日摄入热量。 */
    default Map<String, Object> history(long userId, String start, String end) {
        return Map.of(
                "checked", checkedDates(userId, start, end),
                "trained", trainedDates(userId, start, end),
                "energy", dailyEnergy(userId, start, end));
    }

    /** 读取用户全部训练计划及各计划的训练日，并附带可供选择的动作库。 */
    default Map<String, Object> plans(long userId) {
        var plans = listPlans(userId);
        for (var plan : plans) plan.put("days", planDays(plan.get("id")));
        return Map.of("plans", plans, "library", library());
    }

    /** 列出用户已启用的训练计划，供计算每日计划训练时使用。 */
    @Select("SELECT id,name,mode FROM training_plans WHERE user_id=#{userId} AND active=TRUE ORDER BY id DESC")
    List<Map<String, Object>> activePlans(@Param("userId") long userId);

    /** 判断用户是否创建过训练计划，包括已停用的计划。 */
    @Select("SELECT EXISTS(SELECT 1 FROM training_plans WHERE user_id=#{userId})")
    Boolean hasPlans(@Param("userId") long userId);

    /** 按计划顺序加载未归档的训练日及其动作。 */
    default List<Map<String, Object>> planDays(Object planId) {
        var days = listPlanDays(planId);
        days.forEach(this::loadDayExercises);
        return days;
    }

    /** 按训练日 ID 读取历史训练日及其动作，包括归档后仍需展示的训练日。 */
    default Map<String, Object> completedPlanDay(Object dayId) {
        var day = findPlanDay(dayId);
        loadDayExercises(day);
        return day;
    }

    /** 合并训练日主表中的首个动作和关联表中的后续动作，按计划顺序填入训练日。 */
    private void loadDayExercises(Map<String, Object> day) {
        day.put("exercises", listPlanDayExercises(day.get("id")));
    }

    /** 在事务中锁定该用户的指定计划，并确认计划存在且属于该用户。 */
    default boolean lockPlan(long userId, long planId) {
        return !findPlanForUpdate(userId, planId).isEmpty();
    }

    /** 修改训练计划的名称和编排模式。 */
    @Update("UPDATE training_plans SET name=#{name},mode=#{mode} WHERE id=#{planId}")
    void editPlan(@Param("planId") long planId, @Param("name") String name, @Param("mode") String mode);

    /** 更新训练日的名称、首个动作、星期和顺序，再清理原有的后续动作关联。 */
    default void editPlanDay(long dayId, String label, long exercise, Integer weekday, int seq) {
        updatePlanDay(label, exercise, weekday, seq, dayId);
        deletePlanDayExercises(dayId);
    }

    /** 归档训练日，使其退出当前计划安排，同时保留历史记录的引用。 */
    @Insert("INSERT INTO archived_training_plan_days(plan_day_id) VALUES(#{dayId})")
    void archivePlanDay(@Param("dayId") long dayId);

    /** 在事务中锁定该用户已启用的指定计划，并读取计划名称和模式。 */
    @Select("""
            SELECT name,mode FROM training_plans WHERE user_id=#{userId} AND id=#{planId} AND active=TRUE FOR UPDATE
            """)
    List<Map<String, Object>> lockActivePlan(@Param("userId") long userId, @Param("planId") long planId);

    /** 查询指定训练计划在某天已完成的训练日 ID。 */
    @Select("SELECT plan_day_id FROM training_sessions WHERE plan_id=#{planId} AND trained_on=#{day}")
    List<Long> completedTrainingDays(@Param("planId") Object planId, @Param("day") LocalDate day);

    /** 保存一次计划训练及其计划名称和训练日名称，并返回新训练会话的 ID。 */
    default long insertTrainingSession(
            long planId, long planDayId, LocalDate day, String name, String label) {
        saveTrainingSession(planId, planDayId, day, name, label);
        return lastSessionId();
    }

    /** 将一条动作训练记录关联到对应的计划训练会话。 */
    @Insert("INSERT INTO training_session_workouts(session_id,workout_id) VALUES(#{sessionId},#{workoutId})")
    void linkSessionWorkout(@Param("sessionId") long sessionId, @Param("workoutId") String workoutId);

    /** 读取截至指定日期的最近一次计划完成记录，供计算循环计划进度。 */
    @Select("""
            SELECT plan_day_id,completed_on FROM training_plan_completions
            WHERE plan_id=#{planId} AND completed_on<=#{day} ORDER BY completed_on DESC LIMIT 1
            """)
    List<Map<String, Object>> latestPlanCompletion(@Param("planId") Object planId, @Param("day") LocalDate day);

    /** 为训练计划写入一条完成记录，标明完成日期和对应训练日。 */
    @Insert("INSERT INTO training_plan_completions(plan_id,completed_on,plan_day_id) VALUES(#{planId},#{day},#{planDayId})")
    void completePlanDay(
            @Param("planId") long planId,
            @Param("planDayId") long planDayId,
            @Param("day") LocalDate day);

    /** 列出用户指定日期的日程及各事项的完成状态。 */
    @Select("SELECT id,title,done FROM daily_schedule WHERE user_id=#{userId} AND day=#{day} ORDER BY id")
    List<Map<String, Object>> schedule(@Param("userId") long userId, @Param("day") String day);

    /** 为用户新建训练计划，保存名称、编排模式和启用状态。 */
    @Insert("INSERT INTO training_plans(user_id,name,mode,active) VALUES(#{uid},#{name},#{mode},#{active})")
    void insertPlan(
            @Param("uid") long uid,
            @Param("name") String name,
            @Param("mode") String mode,
            @Param("active") boolean active);

    /** 获取当前数据库连接刚生成的计划 ID，用于添加训练日。 */
    @Select("SELECT LAST_INSERT_ID()")
    String lastPlanId();

    /** 更新用户指定计划的名称、编排模式和启用状态。 */
    @Update("UPDATE training_plans SET name=#{name},mode=#{mode},active=#{active} WHERE user_id=#{uid} AND id=#{id}")
    int updatePlan(
            @Param("uid") long uid,
            @Param("id") String id,
            @Param("name") String name,
            @Param("mode") String mode,
            @Param("active") boolean active);

    /** 清除指定计划的所有训练日，供重新编排计划时使用。 */
    @Delete("DELETE FROM training_plan_days WHERE plan_id=#{id}")
    void deletePlanDays(@Param("id") String id);

    /** 为计划添加训练日，保存名称、首个动作、星期和顺序。 */
    @Insert("""
            INSERT INTO training_plan_days(plan_id,label,exercise_id,weekday,seq) VALUES(#{plan},#{label},#{exercise},#{weekday},#{seq})
            """)
    void addPlanDay(
            @Param("plan") String plan,
            @Param("label") String label,
            @Param("exercise") String exercise,
            @Param("weekday") Integer weekday,
            @Param("seq") int seq);

    /** 为训练日关联一个后续动作并记录其顺序。 */
    @Insert("INSERT INTO training_plan_day_exercises(plan_day_id,exercise_id,seq) VALUES(#{planDayId},#{exerciseId},#{seq})")
    void addPlanDayExercise(
            @Param("planDayId") String planDayId,
            @Param("exerciseId") Long exerciseId,
            @Param("seq") int seq);

    /** 删除用户指定的训练计划。 */
    @Delete("DELETE FROM training_plans WHERE user_id=#{uid} AND id=#{id}")
    void deletePlan(@Param("uid") long uid, @Param("id") String id);

    /** 切换用户指定训练计划的启用状态。 */
    @Update("UPDATE training_plans SET active=1-active WHERE user_id=#{uid} AND id=#{id}")
    int togglePlan(@Param("uid") long uid, @Param("id") String id);

    /** 为用户指定日期新增一条未完成的日程事项。 */
    @Insert("INSERT INTO daily_schedule(user_id,day,title,done) VALUES(#{uid},#{day},#{title},0)")
    void insertSchedule(@Param("uid") long uid, @Param("day") String day, @Param("title") String title);

    /** 删除用户指定日期的日程事项。 */
    @Delete("DELETE FROM daily_schedule WHERE user_id=#{uid} AND day=#{day} AND id=#{id}")
    void deleteSchedule(@Param("uid") long uid, @Param("day") String day, @Param("id") String id);

    /** 切换用户指定日程事项的完成状态。 */
    @Update("UPDATE daily_schedule SET done=1-done WHERE user_id=#{uid} AND day=#{day} AND id=#{id}")
    void toggleSchedule(@Param("uid") long uid, @Param("day") String day, @Param("id") String id);

    /** 设置用户指定日期的打卡状态，打卡时写入记录，取消时删除记录。 */
    default void setChecked(long userId, String day, boolean checked) {
        if (checked) {
            insertCheckin(userId, day);
        } else {
            deleteCheckin(userId, day);
        }
    }

    /** 删除用户指定日期的一条饮食记录。 */
    @Delete("DELETE FROM foods WHERE user_id=#{userId} AND day=#{day} AND id=#{id}")
    void deleteFood(@Param("userId") long userId, @Param("day") String day, @Param("id") String id);

    /** 删除用户指定日期的一条训练记录。 */
    @Delete("DELETE FROM workouts WHERE user_id=#{userId} AND day=#{day} AND id=#{id}")
    void deleteWorkout(@Param("userId") long userId, @Param("day") String day, @Param("id") String id);

    /** 新增一条手工填写的饮食记录，保存餐次、份量、克重和热量。 */
    @Insert("""
            INSERT INTO foods(user_id,meal,name,portion,grams,density,kcal,day) VALUES(#{userId},#{meal},#{name},#{portion},#{grams},#{density},#{kcal},#{day})
            """)
    void insertFood(
            @Param("userId") long userId,
            @Param("meal") String meal,
            @Param("name") String name,
            @Param("portion") String portion,
            @Param("grams") double grams,
            @Param("density") double density,
            @Param("kcal") double kcal,
            @Param("day") String day);

    /** 更新用户指定日期的手工饮食记录，包括餐次、份量、克重和热量。 */
    @Update("""
            UPDATE foods SET meal=#{meal},name=#{name},portion=#{portion},grams=#{grams},density=#{density},kcal=#{kcal} WHERE user_id=#{userId} AND day=#{day} AND id=#{id}
            """)
    int updateFood(
            @Param("userId") long userId,
            @Param("meal") String meal,
            @Param("name") String name,
            @Param("portion") String portion,
            @Param("grams") double grams,
            @Param("density") double density,
            @Param("kcal") double kcal,
            @Param("day") String day,
            @Param("id") String id);

    /** 解除饮食记录与食物目录的关联，供改为手工录入时使用。 */
    @Delete("DELETE FROM food_catalog_entries WHERE food_id=#{id}")
    void unlinkCatalog(@Param("id") String id);

    /** 按动作 ID 查询动作名称及训练类型，供保存训练记录时使用。 */
    @Select("SELECT name,kind FROM exercises WHERE id=#{id}")
    List<Map<String, Object>> findExercise(@Param("id") String id);

    /** 新增用户指定日期的一条动作训练记录，保存动作名称和训练时长。 */
    @Insert("INSERT INTO workouts(user_id,day,name,minutes) VALUES(#{userId},#{day},#{name},#{minutes})")
    void insertWorkout(
            @Param("userId") long userId,
            @Param("day") String day,
            @Param("name") String name,
            @Param("minutes") Double minutes);

    /** 获取当前数据库连接刚生成的训练记录 ID，用于保存训练组或关联计划训练。 */
    @Select("SELECT LAST_INSERT_ID()")
    String lastWorkoutId();

    /** 更新用户指定日期的动作训练记录名称和时长。 */
    @Update("UPDATE workouts SET name=#{name},minutes=#{minutes} WHERE user_id=#{userId} AND day=#{day} AND id=#{id}")
    int updateWorkout(
            @Param("userId") long userId,
            @Param("name") String name,
            @Param("minutes") Double minutes,
            @Param("day") String day,
            @Param("id") String id);

    /** 清除一条训练记录的所有训练组，供重新保存组数和重量时使用。 */
    @Delete("DELETE FROM sets WHERE workout=#{id}")
    void deleteSets(@Param("id") String id);

    /** 为训练记录添加一组数据，保存组序、次数和重量。 */
    @Insert("INSERT INTO sets VALUES(#{id},#{sequence},#{reps},#{kg})")
    void insertSet(
            @Param("id") String id,
            @Param("sequence") int sequence,
            @Param("reps") int reps,
            @Param("kg") Double kg);

    /** 读取当日训练记录及关联的计划会话。 */
    @Select("""
            SELECT w.id,w.day,w.name,w.minutes,s.id AS session_id,s.plan_name,s.day_label
            FROM workouts w LEFT JOIN training_session_workouts link ON link.workout_id=w.id
            LEFT JOIN training_sessions s ON s.id=link.session_id
            WHERE w.user_id=#{userId} AND w.day=#{day} ORDER BY w.id
            """)
    List<Map<String, Object>> dailyWorkouts(@Param("userId") long userId, @Param("day") String day);

    /** 读取动作训练记录的各组数据。 */
    @Select("SELECT reps,kg FROM sets WHERE workout=#{workoutId} ORDER BY seq")
    List<Map<String, Object>> workoutSets(@Param("workoutId") Object workoutId);

    /** 查询用户当天的打卡记录数。 */
    @Select("SELECT count(*) FROM checkins WHERE user_id=#{userId} AND day=#{day}")
    Integer checkinCount(@Param("userId") long userId, @Param("day") String day);

    /** 读取当日饮食记录及对应的目录编号。 */
    @Select("""
            SELECT f.id,f.day,f.meal,f.name,f.portion,f.grams,f.density,f.kcal,e.catalog_id FROM foods f LEFT JOIN food_catalog_entries e ON e.food_id=f.id WHERE f.user_id=#{userId} AND f.day=#{day} ORDER BY f.id
            """)
    List<Map<String, Object>> dailyFoods(@Param("userId") long userId, @Param("day") String day);

    /** 查询时间范围内的打卡日期。 */
    @Select("SELECT day FROM checkins WHERE user_id=#{userId} AND day BETWEEN #{start} AND #{end}")
    List<String> checkedDates(
            @Param("userId") long userId,
            @Param("start") String start,
            @Param("end") String end);

    /** 查询时间范围内的训练日期。 */
    @Select("SELECT DISTINCT day FROM workouts WHERE user_id=#{userId} AND day BETWEEN #{start} AND #{end}")
    List<String> trainedDates(
            @Param("userId") long userId,
            @Param("start") String start,
            @Param("end") String end);

    /** 汇总时间范围内每天的摄入热量。 */
    @Select("SELECT day,SUM(kcal) AS kcal FROM foods WHERE user_id=#{userId} AND day BETWEEN #{start} AND #{end} GROUP BY day")
    List<Map<String, Object>> dailyEnergy(
            @Param("userId") long userId,
            @Param("start") String start,
            @Param("end") String end);

    /** 读取用户的训练计划基本资料。 */
    @Select("SELECT id,name,mode,active FROM training_plans WHERE user_id=#{userId} ORDER BY id DESC")
    List<Map<String, Object>> listPlans(@Param("userId") long userId);

    /** 查询计划中未归档的训练日。 */
    @Select("""
            SELECT id,label,exercise_id,weekday,seq FROM training_plan_days
            WHERE plan_id=#{planId} AND id NOT IN (SELECT plan_day_id FROM archived_training_plan_days) ORDER BY seq,id
            """)
    List<Map<String, Object>> listPlanDays(@Param("planId") Object planId);

    /** 按 ID 查询训练日的基本资料。 */
    @Select("SELECT id,label,exercise_id,weekday,seq FROM training_plan_days WHERE id=#{dayId}")
    Map<String, Object> findPlanDay(@Param("dayId") Object dayId);

    /** 查询训练日的首个动作和后续动作。 */
    @Select("""
            SELECT e.id,e.name,e.kind FROM exercises e JOIN (
            SELECT exercise_id,0 AS seq FROM training_plan_days WHERE id=#{dayId}
            UNION ALL
            SELECT exercise_id,seq FROM training_plan_day_exercises WHERE plan_day_id=#{dayId}
            ) selected ON selected.exercise_id=e.id ORDER BY selected.seq
            """)
    List<Map<String, Object>> listPlanDayExercises(@Param("dayId") Object dayId);

    /** 查询并锁定该用户指定的计划。 */
    @Select("SELECT id FROM training_plans WHERE user_id=#{userId} AND id=#{planId} FOR UPDATE")
    List<Map<String, Object>> findPlanForUpdate(@Param("userId") long userId, @Param("planId") long planId);

    /** 修改训练日的基本资料和首个动作。 */
    @Update("""
            UPDATE training_plan_days SET label=#{label},exercise_id=#{exercise},weekday=#{weekday},seq=#{seq} WHERE id=#{dayId}
            """)
    void updatePlanDay(
            @Param("label") String label,
            @Param("exercise") long exercise,
            @Param("weekday") Integer weekday,
            @Param("seq") int seq,
            @Param("dayId") long dayId);

    /** 清除训练日的后续动作关联。 */
    @Delete("DELETE FROM training_plan_day_exercises WHERE plan_day_id=#{dayId}")
    void deletePlanDayExercises(@Param("dayId") long dayId);

    /** 写入一次计划训练的会话记录。 */
    @Insert("""
            INSERT INTO training_sessions(plan_id,plan_day_id,trained_on,plan_name,day_label) VALUES(#{planId},#{planDayId},#{day},#{name},#{label})
            """)
    void saveTrainingSession(
            @Param("planId") long planId,
            @Param("planDayId") long planDayId,
            @Param("day") LocalDate day,
            @Param("name") String name,
            @Param("label") String label);

    /** 获取当前连接刚生成的训练会话 ID。 */
    @Select("SELECT LAST_INSERT_ID()")
    Long lastSessionId();

    /** 写入指定日期的打卡记录。 */
    @Insert("INSERT INTO checkins(user_id,day) VALUES(#{userId},#{day}) ON DUPLICATE KEY UPDATE day=checkins.day")
    void insertCheckin(@Param("userId") long userId, @Param("day") String day);

    /** 取消指定日期的打卡。 */
    @Delete("DELETE FROM checkins WHERE user_id=#{userId} AND day=#{day}")
    void deleteCheckin(@Param("userId") long userId, @Param("day") String day);
}
