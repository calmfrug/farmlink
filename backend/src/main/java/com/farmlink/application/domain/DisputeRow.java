package com.farmlink.application.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record DisputeRow(
    Long id,
    Long scheduleId,
    Long applicationId,
    LocalDate workDate,
    Long jobId,
    String jobTitle,
    LocalTime startTime,
    Long posterId,
    String posterName,
    Long workerId,
    String workerName,
    DisputeStatus status,
    String reason,
    LocalDateTime checkinAt,
    CheckinType checkinType,
    LocalDateTime noShowAt,
    Long adminId,
    String adminName,
    String adminComment,
    LocalDateTime createdAt,
    LocalDateTime processedAt) {}
