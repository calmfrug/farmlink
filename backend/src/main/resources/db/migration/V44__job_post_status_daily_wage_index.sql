ALTER TABLE job_post
    ADD INDEX idx_job_post_status_daily_wage (status, daily_wage, id),
    ALGORITHM=INPLACE, LOCK=NONE;
