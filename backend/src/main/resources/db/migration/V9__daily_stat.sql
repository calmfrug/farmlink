CREATE TABLE daily_stat (
    stat_date         DATE        NOT NULL,
    region_code       VARCHAR(20) COLLATE utf8mb4_0900_as_cs NOT NULL,
    posted_count      INT         NOT NULL DEFAULT 0,
    headcount_sum     INT         NOT NULL DEFAULT 0,
    accepted_count    INT         NOT NULL DEFAULT 0,
    application_count INT         NOT NULL DEFAULT 0,
    settlement_amount BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (stat_date, region_code)
);
