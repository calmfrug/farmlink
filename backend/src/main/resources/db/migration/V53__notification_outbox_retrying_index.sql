ALTER TABLE notification_outbox
    ADD COLUMN retrying BOOLEAN GENERATED ALWAYS AS (attempt_count > 0) VIRTUAL NOT NULL AFTER attempt_count,
    ALGORITHM=INSTANT;
ALTER TABLE notification_outbox
    ADD INDEX idx_notification_outbox_status_retrying_next_attempt_at (status, retrying, next_attempt_at),
    ALGORITHM=INPLACE, LOCK=NONE;
