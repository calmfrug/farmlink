ALTER TABLE job_post
    ADD INDEX idx_job_post_poster_status (poster_id, status),
    ALGORITHM=INPLACE, LOCK=NONE;
