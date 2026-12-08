package com.farmlink.job.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record JobSummaryRow(
    Long id,
    String title,
    String regionCode,
    String regionName,
    String cropCode,
    String cropName,
    String workTypeCode,
    String workTypeName,
    LocalDate firstWorkDate,
    LocalDate lastWorkDate,
    int workDayCount,
    int dailyWage,
    int headcount,
    int acceptedCount,
    JobStatus status,
    Long posterId,
    String posterName,
    String posterGradeCode,
    Long thumbnailFileId,
    LocalDateTime createdAt) {}
