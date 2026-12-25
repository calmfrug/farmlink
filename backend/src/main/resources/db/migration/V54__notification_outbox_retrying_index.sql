ALTER TABLE notification_outbox
    ADD INDEX idx_notification_outbox_status_retrying_next_attempt_at (status, retrying, next_attempt_at),
    ALGORITHM=INPLACE, LOCK=NONE;
