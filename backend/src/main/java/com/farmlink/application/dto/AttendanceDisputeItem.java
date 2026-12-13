package com.farmlink.application.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.application.domain.DisputeStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record AttendanceDisputeItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) Long scheduleId,
    @Schema(requiredMode = REQUIRED) Long applicationId,
    @Schema(requiredMode = REQUIRED) LocalDate workDate,
    @Schema(requiredMode = REQUIRED) DisputeJobRef job,
    @Schema(requiredMode = REQUIRED) DisputeMemberRef poster,
    @Schema(requiredMode = REQUIRED) DisputeMemberRef worker,
    @Schema(requiredMode = REQUIRED) DisputeStatus status,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(nullable = true) OffsetDateTime processedAt) {}
