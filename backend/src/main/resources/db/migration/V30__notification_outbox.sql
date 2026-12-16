CREATE TABLE notification_outbox (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    notification_id BIGINT       NOT NULL,
    member_id       BIGINT       NOT NULL,
    type            VARCHAR(30)  NOT NULL,
    channel         VARCHAR(20)  NOT NULL DEFAULT 'WEB_PUSH',
    status          VARCHAR(10)  NOT NULL DEFAULT 'PENDING',
    attempt_count   INT          NOT NULL DEFAULT 0,
    send_after      DATETIME     NOT NULL,
    next_attempt_at DATETIME     NOT NULL,
    last_error      VARCHAR(100) NULL,
    sent_at         DATETIME     NULL,
    created_at      DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE INDEX uk_notification_outbox_notification_id (notification_id),
    INDEX idx_notification_outbox_status_send_after_next_attempt_at (status, send_after, next_attempt_at),
    INDEX idx_notification_outbox_status_id (status, id)
);
