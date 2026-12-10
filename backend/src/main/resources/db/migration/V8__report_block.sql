CREATE TABLE report (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    reporter_id    BIGINT        NOT NULL,
    target_id      BIGINT        NOT NULL,
    job_post_id    BIGINT        NULL,
    application_id BIGINT        NULL,
    reason_type    VARCHAR(20)   COLLATE utf8mb4_0900_as_cs NOT NULL,
    content        VARCHAR(1000) NOT NULL,
    status         VARCHAR(10)   NOT NULL DEFAULT 'RECEIVED',
    active_key     BIGINT        GENERATED ALWAYS AS (
        CASE WHEN status = 'RECEIVED' THEN target_id END
    ) STORED,
    admin_id       BIGINT        NULL,
    admin_comment  VARCHAR(500)  NULL,
    block_id       BIGINT        NULL,
    created_at     DATETIME      NOT NULL,
    processed_at   DATETIME      NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_report_reporter FOREIGN KEY (reporter_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_report_target FOREIGN KEY (target_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_report_job_post FOREIGN KEY (job_post_id) REFERENCES job_post (id) ON DELETE RESTRICT,
    CONSTRAINT fk_report_application FOREIGN KEY (application_id) REFERENCES job_application (id) ON DELETE RESTRICT,
    CONSTRAINT fk_report_admin FOREIGN KEY (admin_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT uk_report_reporter_active UNIQUE (reporter_id, active_key),
    INDEX idx_report_status_created (status, created_at),
    INDEX idx_report_target (target_id),
    INDEX idx_report_job_post (job_post_id),
    INDEX idx_report_application (application_id),
    INDEX idx_report_admin (admin_id),
    INDEX idx_report_block (block_id)
);

CREATE TABLE member_block (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    member_low_id  BIGINT       NOT NULL,
    member_high_id BIGINT       NOT NULL,
    report_id      BIGINT       NULL,
    reason         VARCHAR(500) NOT NULL,
    blocked_by     BIGINT       NOT NULL,
    active_key     BIGINT       GENERATED ALWAYS AS (
        CASE WHEN released_at IS NULL THEN member_high_id END
    ) STORED,
    created_at     DATETIME     NOT NULL,
    released_at    DATETIME     NULL,
    released_by    BIGINT       NULL,
    release_reason VARCHAR(500) NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_member_block_low FOREIGN KEY (member_low_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_member_block_high FOREIGN KEY (member_high_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_member_block_report FOREIGN KEY (report_id) REFERENCES report (id) ON DELETE RESTRICT,
    CONSTRAINT fk_member_block_blocked_by FOREIGN KEY (blocked_by) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_member_block_released_by FOREIGN KEY (released_by) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT ck_member_block_order CHECK (member_low_id < member_high_id),
    CONSTRAINT uk_member_block_active UNIQUE (member_low_id, active_key),
    INDEX idx_member_block_high_released (member_high_id, released_at),
    INDEX idx_member_block_low_released (member_low_id, released_at),
    INDEX idx_member_block_report (report_id),
    INDEX idx_member_block_blocked_by (blocked_by),
    INDEX idx_member_block_released_by (released_by)
);

ALTER TABLE report
    ADD CONSTRAINT fk_report_block FOREIGN KEY (block_id) REFERENCES member_block (id) ON DELETE RESTRICT;
