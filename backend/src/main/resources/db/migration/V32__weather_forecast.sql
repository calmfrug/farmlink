CREATE TABLE weather_forecast (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    nx         SMALLINT     NOT NULL,
    ny         SMALLINT     NOT NULL,
    fcst_at    DATETIME     NOT NULL,
    base_at    DATETIME     NOT NULL,
    tmp        SMALLINT     NULL DEFAULT NULL,
    pop        TINYINT      NULL DEFAULT NULL,
    pty        TINYINT      NULL DEFAULT NULL,
    sky        TINYINT      NULL DEFAULT NULL,
    wsd        DECIMAL(4,1) NULL DEFAULT NULL,
    pcp        VARCHAR(20)  NULL DEFAULT NULL,
    sno        VARCHAR(20)  NULL DEFAULT NULL,
    fetched_at DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE INDEX uk_weather_forecast_nx_ny_fcst_at (nx, ny, fcst_at),
    INDEX idx_weather_forecast_fcst_at (fcst_at)
);
