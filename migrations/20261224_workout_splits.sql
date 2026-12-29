-- Workout Splits page: up to 10 saved splits per member, one of them current (workout_plans.active).
-- `listed` marks the plans the page shows and counts. Plans from before the page stay hidden unless
-- they're current, since older apps switched one off with every new plan. plan_switches remembers
-- each change of the current split, so the app can show earlier days of the week with the split
-- that was current then. Local and test databases add these by themselves (ddl-auto=update); run
-- this by hand on shared databases, after 20261224_day_session_resume.sql and before the backend
-- that reads them starts.
ALTER TABLE workout_plans ADD COLUMN IF NOT EXISTS listed BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS plan_switches (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    from_plan_id BIGINT,
    to_plan_id BIGINT,
    switched_at TIMESTAMP(6) WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_plan_switches_user_time ON plan_switches (user_id, switched_at);
