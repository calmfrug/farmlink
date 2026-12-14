ALTER TABLE job_post
    CHANGE COLUMN reject_reason hidden_reason VARCHAR(500) NULL,
    ADD COLUMN hidden_by BIGINT NULL AFTER hidden_reason,
    ADD COLUMN hidden_at DATETIME NULL AFTER hidden_by,
    ALTER COLUMN status SET DEFAULT 'OPEN',
    ADD INDEX idx_job_post_hidden_by (hidden_by),
    ADD CONSTRAINT fk_job_post_hidden_by FOREIGN KEY (hidden_by) REFERENCES member (id) ON DELETE RESTRICT;

UPDATE job_post SET status = 'HIDDEN', hidden_at = updated_at WHERE status = 'REJECTED';

UPDATE job_post SET status = 'OPEN' WHERE status = 'PENDING';

DELETE FROM notification WHERE type IN ('JOB_APPROVED', 'JOB_REJECTED');
