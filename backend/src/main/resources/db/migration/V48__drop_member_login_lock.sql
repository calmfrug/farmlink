ALTER TABLE member
    DROP COLUMN login_fail_count,
    DROP COLUMN login_locked_until,
    ALGORITHM=INSTANT;
