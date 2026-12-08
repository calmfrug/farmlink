package com.farmlink.job.dto;

import com.farmlink.job.domain.JobStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

public record JobDetail(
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
    Boolean deletable,
    String address,
    @JsonFormat(pattern = "HH:mm") LocalTime startTime,
    @JsonFormat(pattern = "HH:mm") LocalTime endTime,
    String description,
    List<LocalDate> workDates,
    List<JobFileItem> files,
    JobPosterSummary poster,
    String rejectReason,
    String cancelReason,
    MyApplicationRef myApplication,
    Boolean hasActiveApplications) {}
