ALTER TABLE job_post
    DROP INDEX idx_job_post_poster_status,
    ALGORITHM=INPLACE, LOCK=NONE;
