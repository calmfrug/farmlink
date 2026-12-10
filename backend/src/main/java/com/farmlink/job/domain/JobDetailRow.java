package com.farmlink.job.domain;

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
    String address,
    LocalTime startTime,
    LocalTime endTime,
    int headcount,
    int acceptedCount,
    int dailyWage,
    String description,
    LocalDate firstWorkDate,
    LocalDate lastWorkDate,
    JobStatus status,
    String rejectReason,
    String cancelReason,
    LocalDateTime createdAt,
    Long posterId,
    String posterName,
    String posterGradeCode,
    long posterRatingSum,
    int posterReviewCount,
    int posterCompletedCount) {}
