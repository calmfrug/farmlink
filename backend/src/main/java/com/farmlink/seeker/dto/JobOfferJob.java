package com.farmlink.seeker.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.job.domain.JobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

public record JobOfferJob(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String title,
    @Schema(requiredMode = REQUIRED) JobStatus status,
    @Schema(requiredMode = REQUIRED) String regionCode,
    @Schema(requiredMode = REQUIRED) String regionName,
    @Schema(requiredMode = REQUIRED) LocalDate firstWorkDate,
    @Schema(requiredMode = REQUIRED) LocalDate lastWorkDate,
    @Schema(requiredMode = REQUIRED) List<LocalDate> workDates,
    @Schema(requiredMode = REQUIRED) int dailyWage,
    @Schema(requiredMode = REQUIRED) int remainingHeadcount) {}
