CREATE TABLE seeker_post (
    id                   BIGINT        NOT NULL AUTO_INCREMENT,
    member_id            BIGINT        NOT NULL,
    title                VARCHAR(100)  NOT NULL,
    region_code          VARCHAR(20)   COLLATE utf8mb4_0900_as_cs NOT NULL,
    work_type_code       VARCHAR(20)   COLLATE utf8mb4_0900_as_cs NULL,
    desired_wage         INT           NOT NULL,
    intro                VARCHAR(1000) NULL,
    first_available_date DATE          NOT NULL,
    last_available_date  DATE          NOT NULL,
    status               VARCHAR(10)   NOT NULL DEFAULT 'OPEN',
    open_key             BIGINT        GENERATED ALWAYS AS (CASE WHEN status = 'OPEN' THEN member_id END) STORED,
    hidden_reason        VARCHAR(500)  NULL,
    hidden_by            BIGINT        NULL,
    hidden_at            DATETIME      NULL,
    closed_at            DATETIME      NULL,
    created_at           DATETIME      NOT NULL,
    updated_at           DATETIME      NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_seeker_post_member (member_id),
    INDEX idx_seeker_post_hidden_by (hidden_by),
    CONSTRAINT fk_seeker_post_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_seeker_post_hidden_by FOREIGN KEY (hidden_by) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT ck_seeker_post_desired_wage CHECK (desired_wage BETWEEN 10000 AND 1000000),
    CONSTRAINT uk_seeker_post_open_key UNIQUE (open_key),
    INDEX idx_seeker_post_status_created (status, created_at, id),
    INDEX idx_seeker_post_region_status_created (region_code, status, created_at),
    INDEX idx_seeker_post_member_status_created (member_id, status, created_at)
);

CREATE TABLE seeker_post_date (
    seeker_post_id BIGINT NOT NULL,
    available_date DATE   NOT NULL,
    PRIMARY KEY (seeker_post_id, available_date),
    CONSTRAINT fk_seeker_post_date_seeker_post FOREIGN KEY (seeker_post_id) REFERENCES seeker_post (id) ON DELETE RESTRICT
);
