CREATE TABLE favorite_worker (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    poster_id  BIGINT   NOT NULL,
    worker_id  BIGINT   NOT NULL,
    created_at DATETIME NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_favorite_worker_poster FOREIGN KEY (poster_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT fk_favorite_worker_worker FOREIGN KEY (worker_id) REFERENCES member (id) ON DELETE RESTRICT,
    CONSTRAINT uk_favorite_worker_poster_id_worker_id UNIQUE (poster_id, worker_id),
    INDEX idx_favorite_worker_worker_id (worker_id)
);
