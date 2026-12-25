ALTER TABLE seeker_post
    DROP INDEX idx_seeker_post_status_created,
    ADD INDEX idx_seeker_post_status_created_id_available (status, created_at, id, last_available_date),
    ALGORITHM=INPLACE, LOCK=NONE;
