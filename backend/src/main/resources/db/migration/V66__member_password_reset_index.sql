ALTER TABLE member
    ADD INDEX idx_member_password_reset_requested_at (password_reset_requested_at),
    ALGORITHM=INPLACE, LOCK=NONE;
