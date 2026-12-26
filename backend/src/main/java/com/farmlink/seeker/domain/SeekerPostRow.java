package com.farmlink.seeker.domain;

import com.farmlink.job.domain.WageType;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record SeekerPostRow(
    Long id,
    String title,
    String regionCode,
    String regionName,
    String workTypeCode,
    String workTypeName,
    int desiredWage,
    WageType desiredWageType,
    String intro,
    LocalDate firstAvailableDate,
    LocalDate lastAvailableDate,
    int availableDayCount,
    SeekerPostStatus status,
    String hiddenReason,
    LocalDateTime hiddenAt,
    LocalDateTime createdAt,
    Long memberId,
    String seekerName,
    String seekerGradeCode,
    long seekerRatingSum,
    int seekerReviewCount,
    int seekerCompletedCount,
    int seekerNoShowCount90d,
    LocalDateTime blindedAt) {}
