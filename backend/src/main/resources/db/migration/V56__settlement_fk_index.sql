ALTER TABLE settlement
    ADD INDEX idx_settlement_poster (poster_id),
    ADD INDEX idx_settlement_worker (worker_id),
    DROP INDEX idx_settlement_poster_status,
    DROP INDEX idx_settlement_worker_status,
    ALGORITHM=INPLACE, LOCK=NONE;
