package com.farmlink.application.domain;

import java.time.LocalDateTime;

public record NewDispute(
    Long scheduleId,
    Long applicationId,
    Long workerId,
    Long posterId,
    String reason,
    LocalDateTime noShowAt,
    LocalDateTime createdAt) {}
