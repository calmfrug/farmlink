ALTER TABLE work_schedule
    ADD COLUMN checkin_at         DATETIME    NULL,
    ADD COLUMN checkin_type       VARCHAR(10) NULL,
    ADD COLUMN checkin_code       CHAR(6)     NULL,
    ADD COLUMN checkin_fail_count INT         NOT NULL DEFAULT 0;

UPDATE work_schedule SET checkin_code = LPAD(FLOOR(RAND() * 1000000), 6, '0');

ALTER TABLE work_schedule MODIFY checkin_code CHAR(6) NOT NULL;
