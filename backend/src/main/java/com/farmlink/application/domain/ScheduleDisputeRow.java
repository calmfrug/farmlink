package com.farmlink.application.domain;

import java.time.LocalDateTime;

public record ScheduleDisputeRow(
    Long id,
    Long scheduleId,
    DisputeStatus status,
    String reason,
    String adminComment,
    LocalDateTime createdAt,
    LocalDateTime processedAt) {}
