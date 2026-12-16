CREATE TABLE push_subscription (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    member_id  BIGINT       NOT NULL,
    endpoint   VARCHAR(500) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    p256dh     VARCHAR(100) NOT NULL,
    auth       VARCHAR(50)  NOT NULL,
    created_at DATETIME     NOT NULL,
    updated_at DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE INDEX uk_push_subscription_endpoint (endpoint),
    INDEX idx_push_subscription_member_created (member_id, created_at)
);

CREATE TABLE notification_setting (
    member_id    BIGINT   NOT NULL,
    push_enabled BOOLEAN  NOT NULL DEFAULT TRUE,
    updated_at   DATETIME NOT NULL,
    PRIMARY KEY (member_id)
);
