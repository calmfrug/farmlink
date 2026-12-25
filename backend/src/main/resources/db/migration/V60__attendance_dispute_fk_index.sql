ALTER TABLE attendance_dispute
    ADD INDEX idx_attendance_dispute_worker (worker_id) INVISIBLE,
    ADD INDEX idx_attendance_dispute_poster (poster_id) INVISIBLE,
    DROP INDEX idx_attendance_dispute_worker_status_processed,
    DROP INDEX idx_attendance_dispute_poster_status_processed,
    ALGORITHM=INPLACE, LOCK=NONE;
