ALTER TABLE job_application
    ADD INDEX idx_job_application_job_post (job_post_id),
    ADD INDEX idx_job_application_applicant (applicant_id);

ALTER TABLE job_application DROP INDEX uk_job_application_active;

ALTER TABLE job_application DROP INDEX idx_job_application_post_applicant_status;

ALTER TABLE job_application DROP INDEX idx_job_application_applicant_status;

ALTER TABLE job_application
    ADD CONSTRAINT uk_job_application_active UNIQUE (active_key, job_post_id),
    ADD INDEX idx_job_application_post_applicant_status (job_post_id, applicant_id, status),
    ADD INDEX idx_job_application_applicant_status (applicant_id, status);
