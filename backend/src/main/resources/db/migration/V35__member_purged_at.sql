ALTER TABLE member
    ADD COLUMN purged_at DATETIME NULL,
    ADD INDEX idx_member_status_purged_at (status, purged_at);
