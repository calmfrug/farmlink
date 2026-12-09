CREATE TABLE settlement (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    application_id BIGINT      NOT NULL,
    poster_id      BIGINT      NOT NULL,
    worker_id      BIGINT      NOT NULL,
    daily_wage     INT         NOT NULL,
    work_days      INT         NOT NULL,
    amount         INT         NOT NULL,
    status         VARCHAR(10) NOT NULL DEFAULT 'UNPAID',
    paid_at        DATETIME    NULL,
    created_at     DATETIME    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_settlement_application FOREIGN KEY (application_id) REFERENCES job_application (id) ON DELETE RESTRICT,
    CONSTRAINT fk_settlement_poster FOREIGN KEY (poster_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_settlement_worker FOREIGN KEY (worker_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT uk_settlement_application UNIQUE (application_id),
    CONSTRAINT ck_settlement_work_days CHECK (work_days >= 1),
    INDEX idx_settlement_poster_status (poster_id, status),
    INDEX idx_settlement_worker_status (worker_id, status),
    INDEX idx_settlement_created_at (created_at)
);

CREATE TABLE review (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    application_id BIGINT       NOT NULL,
    reviewer_id    BIGINT       NOT NULL,
    reviewee_id    BIGINT       NOT NULL,
    rating         TINYINT      NOT NULL,
    comment        VARCHAR(500) NULL,
    created_at     DATETIME     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_review_application FOREIGN KEY (application_id) REFERENCES job_application (id) ON DELETE RESTRICT,
    CONSTRAINT fk_review_reviewer FOREIGN KEY (reviewer_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_review_reviewee FOREIGN KEY (reviewee_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT ck_review_rating CHECK (rating BETWEEN 1 AND 5),
    CONSTRAINT uk_review_application_reviewer UNIQUE (application_id, reviewer_id),
    INDEX idx_review_reviewer (reviewer_id),
    INDEX idx_review_reviewee_created (reviewee_id, created_at)
);
