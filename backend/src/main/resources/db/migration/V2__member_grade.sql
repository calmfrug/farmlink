CREATE TABLE grade_policy (
    grade_code    VARCHAR(10)  NOT NULL,
    grade_name    VARCHAR(20)  NOT NULL,
    sort_order    INT          NOT NULL,
    min_completed INT          NOT NULL,
    min_rating    DECIMAL(2,1) NULL,
    max_penalty   INT          NULL,
    updated_at    DATETIME     NOT NULL,
    PRIMARY KEY (grade_code),
    CONSTRAINT uk_grade_policy_sort_order UNIQUE (sort_order)
);

CREATE TABLE member (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    -- 서버 기본 정렬 규칙은 악센트를 무시하므로, 악센트가 다른 이메일을 같은 값으로 보지 않게 지정한다
    email              VARCHAR(100) COLLATE utf8mb4_0900_as_cs NOT NULL,
    password           VARCHAR(100) NOT NULL,
    name               VARCHAR(50)  NOT NULL,
    phone              VARCHAR(20)  NULL,
    region_code        VARCHAR(20)  NULL,
    member_type        VARCHAR(10)  NOT NULL,
    status             VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE',
    grade_code         VARCHAR(10)  NULL,
    grade_locked_until DATE         NULL,
    login_fail_count   INT          NOT NULL DEFAULT 0,
    login_locked_until DATETIME     NULL,
    withdrawn_at       DATETIME     NULL,
    created_at         DATETIME     NOT NULL,
    updated_at         DATETIME     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_member_email UNIQUE (email),
    INDEX idx_member_type_status (member_type, status),
    INDEX idx_member_grade_code (grade_code),
    CONSTRAINT fk_member_grade_code FOREIGN KEY (grade_code) REFERENCES grade_policy (grade_code)
);

CREATE TABLE member_history (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    member_id  BIGINT       NOT NULL,
    admin_id   BIGINT       NOT NULL,
    action     VARCHAR(20)  NOT NULL,
    changes    JSON         NULL,
    reason     VARCHAR(500) NOT NULL,
    created_at DATETIME     NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_member_history_member_created (member_id, created_at),
    INDEX idx_member_history_admin (admin_id),
    CONSTRAINT fk_member_history_member FOREIGN KEY (member_id) REFERENCES member (id),
    CONSTRAINT fk_member_history_admin FOREIGN KEY (admin_id) REFERENCES member (id)
);

CREATE TABLE grade_history (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    member_id    BIGINT       NOT NULL,
    before_grade VARCHAR(10)  NULL,
    after_grade  VARCHAR(10)  NOT NULL,
    change_type  VARCHAR(10)  NOT NULL,
    reason       VARCHAR(500) NULL,
    locked_until DATE         NULL,
    changed_by   BIGINT       NULL,
    created_at   DATETIME     NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_grade_history_member_created (member_id, created_at),
    INDEX idx_grade_history_changed_by (changed_by),
    CONSTRAINT fk_grade_history_member FOREIGN KEY (member_id) REFERENCES member (id),
    CONSTRAINT fk_grade_history_changed_by FOREIGN KEY (changed_by) REFERENCES member (id)
);

INSERT INTO grade_policy
    (grade_code, grade_name, sort_order, min_completed, min_rating, max_penalty, updated_at)
VALUES
    ('SPROUT', '새싹', 1, 0, NULL, NULL, NOW()),
    ('NORMAL', '일반', 2, 3, 3.0, 2, NOW()),
    ('GOOD', '우수', 3, 10, 4.0, 1, NOW()),
    ('BEST', '최우수', 4, 30, 4.5, 0, NOW());
