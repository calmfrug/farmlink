package com.farmlink.weather.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

public record WeatherAlertTarget(
    Long jobPostId,
    String jobTitle,
    LocalDate workDate,
    BigDecimal latitude,
    BigDecimal longitude,
    LocalTime startTime,
    Long memberId,
    Long applicationId,
    String dedupeKey) {}
