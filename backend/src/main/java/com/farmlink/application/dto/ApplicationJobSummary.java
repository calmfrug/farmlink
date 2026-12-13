package com.farmlink.application.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.job.domain.JobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

public record ApplicationJobSummary(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String title,
    @Schema(requiredMode = REQUIRED) JobStatus status,
    @Schema(requiredMode = REQUIRED) LocalDate firstWorkDate,
    @Schema(requiredMode = REQUIRED) LocalDate lastWorkDate,
    @Schema(requiredMode = REQUIRED) int dailyWage) {}
