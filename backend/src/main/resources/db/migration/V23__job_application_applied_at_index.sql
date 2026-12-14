ALTER TABLE job_application
    ADD INDEX idx_job_application_status_applied_at (status, applied_at);
