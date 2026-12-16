package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.job.domain.JobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record JobSummary(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String title,
    @Schema(requiredMode = REQUIRED) String regionCode,
    @Schema(requiredMode = REQUIRED) String regionName,
    @Schema(requiredMode = REQUIRED) String cropCode,
    @Schema(requiredMode = REQUIRED) String cropName,
    @Schema(requiredMode = REQUIRED) String workTypeCode,
    @Schema(requiredMode = REQUIRED) String workTypeName,
    @Schema(nullable = true) String workDetail,
    @Schema(requiredMode = REQUIRED) LocalDate firstWorkDate,
    @Schema(requiredMode = REQUIRED) LocalDate lastWorkDate,
    @Schema(requiredMode = REQUIRED) int workDayCount,
    @Schema(requiredMode = REQUIRED) int dailyWage,
    @Schema(requiredMode = REQUIRED) int headcount,
    @Schema(requiredMode = REQUIRED) int remainingHeadcount,
    @Schema(requiredMode = REQUIRED) JobStatus status,
    @Schema(requiredMode = REQUIRED) Long posterId,
    @Schema(requiredMode = REQUIRED) String posterName,
    @Schema(nullable = true) String posterGradeCode,
    @Schema(nullable = true) Double posterAvgRating,
    @Schema(nullable = true) Long thumbnailFileId,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(nullable = true) Double distanceKm,
    @Schema(nullable = true) Boolean editable,
    @Schema(nullable = true) Boolean deletable,
    @Schema(nullable = true) String hiddenReason,
    @Schema(nullable = true) OffsetDateTime blindedAt) {}
