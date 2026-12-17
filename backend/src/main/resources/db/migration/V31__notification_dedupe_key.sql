ALTER TABLE notification
    ADD COLUMN dedupe_key VARCHAR(80) NULL,
    ADD UNIQUE INDEX uk_notification_dedupe_key (dedupe_key);
