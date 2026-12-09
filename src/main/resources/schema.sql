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
