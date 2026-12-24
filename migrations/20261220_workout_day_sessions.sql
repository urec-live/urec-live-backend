-- A member's workout for each day of their week: the "session live" state, the on-screen session
-- timer, and the app's copy of the workout while it's in progress. Local and test databases create
-- this table by themselves (ddl-auto=update); run this by hand on shared databases.
CREATE TABLE IF NOT EXISTS workout_day_sessions (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    client_id VARCHAR(60) NOT NULL,
    workout_date DATE NOT NULL,
    day_of_week INTEGER NOT NULL,
    status VARCHAR(16) NOT NULL,
    started_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    finish_by TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    finished_at TIMESTAMP(6) WITH TIME ZONE,
    timer_elapsed_ms BIGINT NOT NULL,
    timer_running_since TIMESTAMP(6) WITH TIME ZONE,
    draft TEXT,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_day_sessions_client UNIQUE (user_id, client_id),
    CONSTRAINT uk_day_sessions_date UNIQUE (user_id, workout_date)
);
