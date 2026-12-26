package com.farmlink.application.domain;

import com.farmlink.job.domain.JobStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record ApplicationRow(
    Long id,
    ApplicationStatus status,
    CanceledBy canceledBy,
    LocalDateTime appliedAt,
    LocalDateTime decidedAt,
    LocalDateTime acceptedAt,
    LocalDateTime canceledAt,
    LocalDateTime finishedAt,
    String cancelReason,
    String rejectReason,
    Long jobId,
    String jobTitle,
    JobStatus jobStatus,
    LocalDate firstWorkDate,
    LocalDate lastWorkDate,
    int dailyWage,
    Integer hourlyWage,
    LocalTime startTime,
    LocalTime endTime,
    int restMinutes,
    String regionName,
    String workAddress,
    Long posterId,
    String posterName,
    String posterPhone,
    Long applicantId,
    String applicantName,
    String applicantPhone,
    String applicantGradeCode,
    Long applicantRatingSum,
    Integer applicantReviewCount,
    Integer applicantCompletedCount,
    Integer applicantNoShowCount90d,
    boolean applicantReviewWritten,
    boolean posterReviewWritten,
    boolean waiting) {}
