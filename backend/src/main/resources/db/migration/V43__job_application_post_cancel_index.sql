ALTER TABLE job_application
    ADD INDEX idx_job_application_post_status_cancel
        (job_post_id, status, canceled_by, canceled_at, accepted_at),
    ALGORITHM=INPLACE, LOCK=NONE;
