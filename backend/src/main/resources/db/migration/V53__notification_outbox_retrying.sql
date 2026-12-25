ALTER TABLE notification_outbox
    ADD COLUMN retrying BOOLEAN GENERATED ALWAYS AS (attempt_count > 0) VIRTUAL NOT NULL AFTER attempt_count,
    ALGORITHM=INSTANT;
