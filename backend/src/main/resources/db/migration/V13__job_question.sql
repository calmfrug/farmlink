CREATE TABLE job_question (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    job_post_id BIGINT       NOT NULL,
    asker_id    BIGINT       NOT NULL,
    content     VARCHAR(500) NOT NULL,
    answer      VARCHAR(500) NULL,
    answered_at DATETIME     NULL,
    created_at  DATETIME     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_job_question_job_post FOREIGN KEY (job_post_id) REFERENCES job_post (id) ON DELETE CASCADE,
    CONSTRAINT fk_job_question_asker FOREIGN KEY (asker_id) REFERENCES member (id) ON DELETE RESTRICT,
    INDEX idx_job_question_job_post_created (job_post_id, created_at),
    INDEX idx_job_question_asker_job_post (asker_id, job_post_id)
);
