ALTER TABLE settlement
    ADD INDEX idx_settlement_poster_status (poster_id, status),
    ADD INDEX idx_settlement_worker_status (worker_id, status),
    ALGORITHM=INPLACE, LOCK=NONE;
