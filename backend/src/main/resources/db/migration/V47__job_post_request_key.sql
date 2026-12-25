ALTER TABLE job_post
    ADD COLUMN request_key VARCHAR(64) NULL,
    ALGORITHM=INSTANT;
ALTER TABLE job_post
    ADD UNIQUE INDEX uk_job_post_poster_request_key (poster_id, request_key),
    ALGORITHM=INPLACE, LOCK=NONE;
