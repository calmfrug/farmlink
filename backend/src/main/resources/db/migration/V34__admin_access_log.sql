CREATE TABLE admin_access_log (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    admin_id         BIGINT       NOT NULL,
    action           VARCHAR(20)  NOT NULL,
    target_member_id BIGINT       NULL,
    summary          VARCHAR(200) NULL,
    created_at       DATETIME     NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_admin_access_log_action_id (action, id),
    INDEX idx_admin_access_log_admin_id_id (admin_id, id)
);
