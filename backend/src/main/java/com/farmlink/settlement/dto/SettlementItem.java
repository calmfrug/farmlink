package com.farmlink.settlement.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.settlement.domain.SettlementStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record SettlementItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) Long applicationId,
    @Schema(requiredMode = REQUIRED) String jobTitle,
    @Schema(requiredMode = REQUIRED) SettlementParty poster,
    @Schema(requiredMode = REQUIRED) SettlementParty worker,
    @Schema(requiredMode = REQUIRED) int dailyWage,
    @Schema(nullable = true) Integer hourlyWage,
    @Schema(nullable = true) Integer workMinutes,
    @Schema(requiredMode = REQUIRED) int workDays,
    @Schema(requiredMode = REQUIRED) int amount,
    @Schema(requiredMode = REQUIRED) SettlementStatus status,
    @Schema(nullable = true) OffsetDateTime paidAt,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt) {}
