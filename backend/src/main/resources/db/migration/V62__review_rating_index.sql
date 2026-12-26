ALTER TABLE review
    DROP INDEX idx_review_reviewee_created,
    ADD INDEX idx_review_reviewee_created_id_rating (reviewee_id, created_at, id, rating),
    ALGORITHM=INPLACE, LOCK=NONE;
