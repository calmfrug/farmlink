ALTER TABLE seeker_post
    ADD COLUMN blinded_at DATETIME NULL,
    ADD COLUMN blind_cleared_at DATETIME NULL,
    ADD INDEX idx_seeker_post_blinded_at (blinded_at);
