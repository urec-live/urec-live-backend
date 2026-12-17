CREATE TABLE IF NOT EXISTS member_measurements (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    weight_kg DOUBLE PRECISION,
    height_cm DOUBLE PRECISION
);

CREATE TABLE IF NOT EXISTS member_weigh_ins (
    user_id BIGINT NOT NULL REFERENCES member_measurements(user_id) ON DELETE CASCADE,
    weighed_on DATE NOT NULL,
    weight_kg DOUBLE PRECISION NOT NULL,
    PRIMARY KEY (user_id, weighed_on)
);
