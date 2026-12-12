ALTER TABLE job_post
    ADD INDEX idx_job_post_status_poster (status, poster_id);
