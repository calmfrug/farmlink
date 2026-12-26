package com.farmlink.settlement.domain;

import java.time.LocalDateTime;

public record SettlementRow(
    Long id,
    Long applicationId,
    Long jobPostId,
    String jobTitle,
    Long posterId,
    String posterName,
    Long workerId,
    String workerName,
    int dailyWage,
    Integer hourlyWage,
    Integer workMinutes,
    int workDays,
    int amount,
    SettlementStatus status,
    LocalDateTime paidAt,
    LocalDateTime createdAt) {}
