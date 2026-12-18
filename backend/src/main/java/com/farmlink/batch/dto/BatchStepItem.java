package com.farmlink.batch.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.batch.domain.BatchExecutionStatus;
import com.farmlink.batch.domain.DailyStep;
import io.swagger.v3.oas.annotations.media.Schema;

public record BatchStepItem(
    @Schema(requiredMode = REQUIRED) DailyStep name,
    @Schema(requiredMode = REQUIRED) BatchExecutionStatus status,
    @Schema(requiredMode = REQUIRED) long readCount,
    @Schema(requiredMode = REQUIRED) long writeCount,
    @Schema(requiredMode = REQUIRED) long skipCount) {}
