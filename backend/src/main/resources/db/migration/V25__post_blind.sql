ALTER TABLE job_post
    ADD COLUMN blinded_at DATETIME NULL,
    ADD COLUMN blind_cleared_at DATETIME NULL,
    ADD INDEX idx_job_post_blinded_at (blinded_at);

ALTER TABLE notification
    MODIFY COLUMN job_post_id BIGINT NULL;
