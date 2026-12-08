CREATE TABLE job_post (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    poster_id       BIGINT       NOT NULL,
    title           VARCHAR(100) NOT NULL,
    region_code     VARCHAR(20)  COLLATE utf8mb4_0900_as_cs NOT NULL,
    crop_code       VARCHAR(20)  COLLATE utf8mb4_0900_as_cs NOT NULL,
    work_type_code  VARCHAR(20)  COLLATE utf8mb4_0900_as_cs NOT NULL,
    address         VARCHAR(200) NOT NULL,
    start_time      TIME         NOT NULL,
    end_time        TIME         NOT NULL,
    headcount       INT          NOT NULL,
    accepted_count  INT          NOT NULL DEFAULT 0,
    daily_wage      INT          NOT NULL,
    description     TEXT         NULL,
    first_work_date DATE         NOT NULL,
    last_work_date  DATE         NOT NULL,
    status          VARCHAR(10)  NOT NULL DEFAULT 'PENDING',
    reject_reason   VARCHAR(500) NULL,
    cancel_reason   VARCHAR(500) NULL,
    completed_at    DATETIME     NULL,
    created_at      DATETIME     NOT NULL,
    updated_at      DATETIME     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_job_post_poster FOREIGN KEY (poster_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT ck_job_post_headcount CHECK (headcount BETWEEN 1 AND 50),
    CONSTRAINT ck_job_post_accepted_count CHECK (accepted_count >= 0 AND accepted_count <= headcount),
    CONSTRAINT ck_job_post_daily_wage CHECK (daily_wage BETWEEN 10000 AND 1000000),
    INDEX idx_job_post_status_created (status, created_at, id),
    INDEX idx_job_post_status_first_work_date (status, first_work_date),
    INDEX idx_job_post_region_status_first_work_date (region_code, status, first_work_date),
    INDEX idx_job_post_status_last_work_date (status, last_work_date),
    INDEX idx_job_post_poster_status (poster_id, status),
    INDEX idx_job_post_status_completed_at (status, completed_at)
);

CREATE TABLE job_post_date (
    job_post_id BIGINT NOT NULL,
    work_date   DATE   NOT NULL,
    PRIMARY KEY (job_post_id, work_date),
    CONSTRAINT fk_job_post_date_job_post FOREIGN KEY (job_post_id) REFERENCES job_post (id) ON DELETE CASCADE
);

CREATE TABLE job_post_file (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    job_post_id   BIGINT       NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    stored_name   VARCHAR(100) NOT NULL,
    content_type  VARCHAR(100) NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    created_at    DATETIME     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_job_post_file_job_post FOREIGN KEY (job_post_id) REFERENCES job_post (id) ON DELETE CASCADE,
    CONSTRAINT uk_job_post_file_stored_name UNIQUE (stored_name),
    INDEX idx_job_post_file_job_post_id (job_post_id, id)
);
