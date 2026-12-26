ALTER TABLE job_post
    ADD COLUMN end_time TIME NULL AFTER start_time,
    ADD COLUMN rest_minutes INT NOT NULL DEFAULT 0 AFTER end_time,
    ADD COLUMN hourly_wage INT NULL AFTER daily_wage,
    ADD CONSTRAINT ck_job_post_end_time CHECK (end_time IS NULL OR end_time > start_time),
    ADD CONSTRAINT ck_job_post_rest_minutes CHECK (rest_minutes BETWEEN 0 AND 240),
    ADD CONSTRAINT ck_job_post_hourly_wage CHECK (
        hourly_wage IS NULL OR hourly_wage BETWEEN 5000 AND 100000),
    ADD CONSTRAINT ck_job_post_hourly_end_time CHECK (hourly_wage IS NULL OR end_time IS NOT NULL);
