ALTER TABLE notification
    ADD INDEX idx_notification_application_type (application_id, type);

ALTER TABLE job_application
    ADD INDEX idx_job_application_applied_at (applied_at);

ALTER TABLE job_application_date
    ADD INDEX idx_job_application_date_work_date (work_date);
