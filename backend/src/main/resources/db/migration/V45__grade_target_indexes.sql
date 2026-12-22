ALTER TABLE review
    ADD INDEX idx_review_created_reviewee (created_at, reviewee_id),
    ALGORITHM=INPLACE, LOCK=NONE;
ALTER TABLE job_application
    ADD INDEX idx_job_application_status_finished (status, finished_at, applicant_id),
    ADD INDEX idx_job_application_canceled_by_at (canceled_by, canceled_at),
    ALGORITHM=INPLACE, LOCK=NONE;
ALTER TABLE attendance_dispute
    ADD INDEX idx_attendance_dispute_processed (processed_at),
    ALGORITHM=INPLACE, LOCK=NONE;
ALTER TABLE member
    ADD INDEX idx_member_grade_locked_until (grade_locked_until),
    ALGORITHM=INPLACE, LOCK=NONE;
