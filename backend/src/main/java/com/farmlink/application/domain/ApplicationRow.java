package com.farmlink.application.domain;

import com.farmlink.job.domain.JobStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;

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
    Long posterId,
    String posterName,
    Long applicantId,
    String applicantName,
    String applicantGradeCode,
    boolean applicantReviewWritten,
    boolean posterReviewWritten) {}
