CREATE TABLE job_application (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    job_post_id   BIGINT       NOT NULL,
    applicant_id  BIGINT       NOT NULL,
    status        VARCHAR(10)  NOT NULL DEFAULT 'APPLIED',
    canceled_by   VARCHAR(10)  NULL,
    active_key    BIGINT       GENERATED ALWAYS AS (
        CASE WHEN status IN ('APPLIED', 'ACCEPTED') THEN applicant_id END
    ) STORED,
    applied_at    DATETIME     NOT NULL,
    decided_at    DATETIME     NULL,
    accepted_at   DATETIME     NULL,
    canceled_at   DATETIME     NULL,
    finished_at   DATETIME     NULL,
    cancel_reason VARCHAR(500) NULL,
    reject_reason VARCHAR(500) NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_job_application_job_post FOREIGN KEY (job_post_id) REFERENCES job_post (id) ON DELETE RESTRICT,
    CONSTRAINT fk_job_application_applicant FOREIGN KEY (applicant_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT uk_job_application_active UNIQUE (job_post_id, active_key),
    INDEX idx_job_application_post_applicant_status (job_post_id, applicant_id, status),
    INDEX idx_job_application_applicant_status (applicant_id, status)
);

CREATE TABLE work_schedule (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    application_id BIGINT      NOT NULL,
    worker_id      BIGINT      NOT NULL,
    work_date      DATE        NOT NULL,
    attendance     VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    checked_at     DATETIME    NULL,
    checked_by     VARCHAR(10) NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_work_schedule_application FOREIGN KEY (application_id) REFERENCES job_application (id) ON DELETE RESTRICT,
    CONSTRAINT fk_work_schedule_worker FOREIGN KEY (worker_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT uk_work_schedule_worker_date UNIQUE (worker_id, work_date),
    INDEX idx_work_schedule_application_date (application_id, work_date),
    INDEX idx_work_schedule_attendance_date (attendance, work_date)
);
