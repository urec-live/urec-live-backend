-- Stores gym-specific display names, aliases, anatomy, and equipment evidence.
CREATE TABLE IF NOT EXISTS gym_exercise_catalog (
    gym_id bigint NOT NULL REFERENCES gyms(id),
    exercise_id bigint NOT NULL REFERENCES exercise(id),
    exercise_key text NOT NULL,
    display_name text NOT NULL,
    aliases text[] NOT NULL,
    details jsonb NOT NULL CHECK (jsonb_typeof(details) = 'object'),
    PRIMARY KEY (gym_id, exercise_key),
    UNIQUE (gym_id, exercise_id)
);
