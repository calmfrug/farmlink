package com.farmlink.job.dto;

import com.farmlink.job.domain.JobStatus;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record JobSummary(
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
    int remainingHeadcount,
    JobStatus status,
    Long posterId,
    String posterName,
    String posterGradeCode,
    Double posterAvgRating,
    Long thumbnailFileId,
    OffsetDateTime createdAt,
    Boolean editable,
    Boolean deletable) {}
