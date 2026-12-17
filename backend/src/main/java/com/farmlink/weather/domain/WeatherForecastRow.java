package com.farmlink.weather.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record WeatherForecastRow(
    int nx,
    int ny,
    LocalDateTime fcstAt,
    LocalDateTime baseAt,
    Integer tmp,
    Integer pop,
    Integer pty,
    Integer sky,
    BigDecimal wsd,
    String pcp,
    String sno,
    LocalDateTime fetchedAt) {}
