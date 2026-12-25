ALTER TABLE notification
    ADD INDEX idx_notification_created (created_at),
    ALGORITHM=INPLACE, LOCK=NONE;
ALTER TABLE notification_outbox
    ADD INDEX idx_notification_outbox_created (created_at),
    ALGORITHM=INPLACE, LOCK=NONE;
