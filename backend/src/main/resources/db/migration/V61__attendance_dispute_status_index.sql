ALTER TABLE attendance_dispute
    ADD INDEX idx_attendance_dispute_worker_status_processed (worker_id, status, processed_at),
    ADD INDEX idx_attendance_dispute_poster_status_processed (poster_id, status, processed_at),
    ALGORITHM=INPLACE, LOCK=NONE;
