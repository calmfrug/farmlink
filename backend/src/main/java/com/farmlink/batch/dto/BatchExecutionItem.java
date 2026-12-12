package com.farmlink.batch.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.batch.domain.BatchExecutionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record BatchExecutionItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) LocalDate targetDate,
    @Schema(requiredMode = REQUIRED) BatchExecutionStatus status,
    @Schema(requiredMode = REQUIRED) OffsetDateTime startedAt,
    @Schema(nullable = true) OffsetDateTime endedAt,
    @Schema(requiredMode = REQUIRED) List<BatchStepItem> steps) {}
