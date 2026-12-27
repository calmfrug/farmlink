ALTER TABLE job_offer
    ADD INDEX idx_job_offer_job_post_offered (job_post_id, offered_at),
    ALGORITHM=INPLACE, LOCK=NONE;
