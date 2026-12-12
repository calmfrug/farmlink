ALTER TABLE member
    ADD COLUMN terms_agreed_at DATETIME NULL AFTER withdrawn_at,
    ADD COLUMN privacy_agreed_at DATETIME NULL AFTER terms_agreed_at;
