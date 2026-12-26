package com.farmlink.job.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record JobSummaryRow(
    Long id,
    String title,
    String regionCode,
    String regionName,
    String cropCode,
    String cropName,
    String workTypeCode,
    String workTypeName,
    String workDetail,
    LocalDate firstWorkDate,
    LocalDate lastWorkDate,
    int workDayCount,
    int dailyWage,
    Integer hourlyWage,
    LocalTime startTime,
    LocalTime endTime,
    int restMinutes,
    int headcount,
    int remainingHeadcount,
    JobStatus status,
    Long posterId,
    String posterName,
    String posterGradeCode,
    long posterRatingSum,
    int posterReviewCount,
    Long thumbnailFileId,
    LocalDateTime createdAt,
    String hiddenReason,
    LocalDateTime blindedAt,
    Double distanceM,
    Integer remainingOnDate) {}
