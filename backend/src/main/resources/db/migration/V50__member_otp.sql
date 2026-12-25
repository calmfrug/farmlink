ALTER TABLE member
    ADD COLUMN otp_secret VARBINARY(20) NULL AFTER temporary_password_expires_at,
    ADD COLUMN otp_pending_secret VARBINARY(20) NULL AFTER otp_secret,
    ADD COLUMN otp_last_step BIGINT NULL AFTER otp_pending_secret,
    ALGORITHM=INSTANT;
