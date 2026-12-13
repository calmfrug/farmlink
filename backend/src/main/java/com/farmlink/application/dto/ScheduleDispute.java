package com.farmlink.application.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.application.domain.DisputeStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record ScheduleDispute(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) DisputeStatus status,
    @Schema(requiredMode = REQUIRED) String reason,
    @Schema(nullable = true) String adminComment,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(nullable = true) OffsetDateTime processedAt) {}
