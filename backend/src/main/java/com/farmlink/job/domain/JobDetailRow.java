package com.farmlink.job.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record JobDetailRow(
    Long id,
    String title,
    String regionCode,
    String regionName,
    String cropCode,
    String cropName,
    String workTypeCode,
    String workTypeName,
    String workDetail,
    String address,
    BigDecimal latitude,
    BigDecimal longitude,
    LocalTime startTime,
    LocalTime endTime,
    int restMinutes,
    int headcount,
    int remainingHeadcount,
    int dailyWage,
    Integer hourlyWage,
    String description,
    LocalDate firstWorkDate,
    LocalDate lastWorkDate,
    JobStatus status,
    String hiddenReason,
    String cancelReason,
    LocalDateTime createdAt,
    Long posterId,
    String posterName,
    String posterGradeCode,
    long posterRatingSum,
    int posterReviewCount,
    int posterCompletedCount,
    LocalDateTime blindedAt) {}
