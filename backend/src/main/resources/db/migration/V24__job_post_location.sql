ALTER TABLE job_post
    ADD COLUMN latitude DECIMAL(9, 6) NULL,
    ADD COLUMN longitude DECIMAL(9, 6) NULL,
    ADD CONSTRAINT ck_job_post_location CHECK (
        (latitude IS NULL AND longitude IS NULL)
        OR (latitude IS NOT NULL AND longitude IS NOT NULL
            AND latitude BETWEEN 33.0 AND 38.7 AND longitude BETWEEN 124.5 AND 132.0)
    ),
    ADD INDEX idx_job_post_status_location (status, latitude, longitude);
