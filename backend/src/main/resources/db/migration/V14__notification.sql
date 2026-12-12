CREATE TABLE notification (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    member_id      BIGINT       NOT NULL,
    type           VARCHAR(40)  NOT NULL,
    message        VARCHAR(200) NOT NULL,
    job_post_id    BIGINT       NOT NULL,
    application_id BIGINT       NULL,
    read_at        DATETIME     NULL,
    created_at     DATETIME     NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_notification_member_created (member_id, created_at),
    INDEX idx_notification_member_read (member_id, read_at)
);
