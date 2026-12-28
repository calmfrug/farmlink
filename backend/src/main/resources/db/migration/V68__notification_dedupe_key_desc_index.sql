ALTER TABLE notification
    DROP INDEX uk_notification_dedupe_key,
    ADD UNIQUE INDEX uk_notification_dedupe_key (dedupe_key DESC),
    ALGORITHM=INPLACE, LOCK=NONE;
