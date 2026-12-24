CREATE TABLE IF NOT EXISTS checkins(day CHAR(10) NOT NULL, user_id BIGINT NOT NULL DEFAULT 0, PRIMARY KEY(user_id,day));
CREATE TABLE IF NOT EXISTS foods(id BIGINT PRIMARY KEY AUTO_INCREMENT, day CHAR(10), meal TEXT, name TEXT, portion TEXT, grams DOUBLE, density DOUBLE, kcal DOUBLE NOT NULL, user_id BIGINT NOT NULL DEFAULT 0, INDEX(user_id,day));
CREATE TABLE IF NOT EXISTS exercises(id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(255) NOT NULL UNIQUE, area TEXT, gear TEXT, kind TEXT, posture TEXT, steps TEXT, mistakes TEXT);
CREATE TABLE IF NOT EXISTS workouts(id BIGINT PRIMARY KEY AUTO_INCREMENT, day CHAR(10), name VARCHAR(255), minutes DOUBLE, user_id BIGINT NOT NULL DEFAULT 0, INDEX(user_id,day), FOREIGN KEY(name) REFERENCES exercises(name));
CREATE TABLE IF NOT EXISTS sets(workout BIGINT, seq INT, reps INT, kg DOUBLE, PRIMARY KEY(workout,seq), FOREIGN KEY(workout) REFERENCES workouts(id) ON DELETE CASCADE);
CREATE TABLE IF NOT EXISTS daily_schedule(id BIGINT PRIMARY KEY AUTO_INCREMENT,user_id BIGINT NOT NULL,day CHAR(10) NOT NULL,title VARCHAR(120) NOT NULL,done BOOLEAN NOT NULL DEFAULT FALSE,INDEX(user_id,day));
CREATE TABLE IF NOT EXISTS training_plans(id BIGINT PRIMARY KEY AUTO_INCREMENT,user_id BIGINT NOT NULL,name VARCHAR(80) NOT NULL,mode VARCHAR(10) NOT NULL,active BOOLEAN NOT NULL DEFAULT TRUE,INDEX(user_id,active));
CREATE TABLE IF NOT EXISTS training_plan_days(id BIGINT PRIMARY KEY AUTO_INCREMENT,plan_id BIGINT NOT NULL,label VARCHAR(80) NOT NULL,exercise_id BIGINT NOT NULL,weekday TINYINT NULL,seq INT NOT NULL,INDEX(plan_id,seq),FOREIGN KEY(plan_id) REFERENCES training_plans(id) ON DELETE CASCADE,FOREIGN KEY(exercise_id) REFERENCES exercises(id));
CREATE TABLE IF NOT EXISTS training_plan_day_exercises (
    plan_day_id BIGINT NOT NULL,
    seq INT NOT NULL,
    exercise_id BIGINT NOT NULL,
    PRIMARY KEY(plan_day_id,seq),
    FOREIGN KEY(plan_day_id) REFERENCES training_plan_days(id) ON DELETE CASCADE,
    FOREIGN KEY(exercise_id) REFERENCES exercises(id)
);
CREATE TABLE IF NOT EXISTS training_plan_completions (
    plan_id BIGINT NOT NULL,
    completed_on DATE NOT NULL,
    plan_day_id BIGINT NOT NULL,
    PRIMARY KEY(plan_id,completed_on),
    FOREIGN KEY(plan_id) REFERENCES training_plans(id) ON DELETE CASCADE,
    FOREIGN KEY(plan_day_id) REFERENCES training_plan_days(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS archived_training_plan_days (
    plan_day_id BIGINT PRIMARY KEY,
    FOREIGN KEY(plan_day_id) REFERENCES training_plan_days(id) ON DELETE CASCADE
);
-- Session snapshots survive edits and deletion of the source plan.
CREATE TABLE IF NOT EXISTS training_sessions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    plan_id BIGINT NOT NULL,
    plan_day_id BIGINT NOT NULL,
    trained_on DATE NOT NULL,
    plan_name VARCHAR(80) NOT NULL,
    day_label VARCHAR(80) NOT NULL,
    UNIQUE (plan_id,trained_on,plan_day_id)
);
CREATE TABLE IF NOT EXISTS training_session_workouts (
    workout_id BIGINT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    FOREIGN KEY(workout_id) REFERENCES workouts(id) ON DELETE CASCADE,
    FOREIGN KEY(session_id) REFERENCES training_sessions(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS users (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    phone VARCHAR(16) NOT NULL UNIQUE,
    password_hash VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS user_training_preferences (
    user_id BIGINT PRIMARY KEY,
    training_experience VARCHAR(12) NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS achievements (
    code VARCHAR(32) PRIMARY KEY,
    title VARCHAR(40) NOT NULL,
    description VARCHAR(120) NOT NULL,
    target INT NOT NULL,
    icon VARCHAR(24) NOT NULL,
    sort_order INT NOT NULL
);
INSERT INTO achievements (code, title, description, target, icon, sort_order) VALUES
    ('FIRST_WORKOUT', '初出茅庐', '完成首次训练', 1, 'flag', 1),
    ('CHECKIN_7', '坚持不懈', '连续签到 7 天', 7, 'calendar', 2),
    ('CHECKIN_30', '自律达人', '连续签到 30 天', 30, 'star', 3),
    ('WORKOUT_100', '百炼成钢', '累计训练 100 场', 100, 'medal', 4),
    ('FOOD_7', '饮食管家', '连续记录饮食 7 天', 7, 'leaf', 5),
    ('VOLUME_10000', '力量突破', '单场训练容量达到 10000 kg', 10000, 'barbell', 6)
ON DUPLICATE KEY UPDATE code = achievements.code;

CREATE TABLE IF NOT EXISTS user_achievements (
    user_id BIGINT NOT NULL,
    code VARCHAR(32) NOT NULL,
    progress DECIMAL(30, 6) NOT NULL,
    unlocked_on DATE,
    read_at DATETIME,
    PRIMARY KEY (user_id, code),
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    FOREIGN KEY (code) REFERENCES achievements(code)
);

CREATE TABLE IF NOT EXISTS achievement_outbox (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    bootstrap_user BIGINT UNIQUE,
    business_day DATE NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'READY',
    attempts INT NOT NULL DEFAULT 0,
    next_run DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    last_error VARCHAR(500),
    finished_at DATETIME,
    INDEX (status, next_run),
    INDEX (finished_at),
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS achievement_consume_log (
    event_id BIGINT PRIMARY KEY,
    processed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (event_id) REFERENCES achievement_outbox(id) ON DELETE CASCADE
);

-- 使用 Unix 毫秒时间戳，避免数据库连接时区影响开抢边界。
CREATE TABLE IF NOT EXISTS course_session (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(80) NOT NULL,
    coach VARCHAR(80) NOT NULL,
    location VARCHAR(120) NOT NULL,
    capacity INT NOT NULL,
    booked INT NOT NULL DEFAULT 0,
    opens BIGINT NOT NULL,
    starts BIGINT NOT NULL,
    ends BIGINT NOT NULL,
    cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 1,
    INDEX (ends),
    CHECK (booked BETWEEN 0 AND capacity)
);

CREATE TABLE IF NOT EXISTS course_booking (
    course_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    ticket CHAR(36) NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL,
    booked_at BIGINT NOT NULL,
    cancelled_at BIGINT,
    PRIMARY KEY (course_id, user_id),
    INDEX (user_id, booked_at),
    FOREIGN KEY (course_id) REFERENCES course_session(id),
    FOREIGN KEY (user_id) REFERENCES users(id)
);
