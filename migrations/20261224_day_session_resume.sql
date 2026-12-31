-- Resume after Finish: when the member last resumed a finished workout. The finish activity timer's
-- 12 hours count from then. Local and test databases add this column by themselves
-- (ddl-auto=update); run this by hand on shared databases, after 20261220_workout_day_sessions.sql.
ALTER TABLE workout_day_sessions ADD COLUMN IF NOT EXISTS resumed_at TIMESTAMP(6) WITH TIME ZONE;
