ALTER TABLE job_post
    DROP INDEX idx_job_post_status_poster,
    ADD INDEX idx_job_post_status_blinded_poster (status, blinded_at, poster_id);
