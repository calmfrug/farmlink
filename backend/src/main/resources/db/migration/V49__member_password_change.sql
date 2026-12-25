ALTER TABLE member
    ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE AFTER credential_version,
    ADD COLUMN temporary_password_expires_at DATETIME NULL AFTER password_change_required,
    ALGORITHM=INSTANT;
