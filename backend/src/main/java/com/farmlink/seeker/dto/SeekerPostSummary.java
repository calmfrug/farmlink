package com.farmlink.seeker.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.job.domain.WageType;
import com.farmlink.seeker.domain.SeekerPostStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record SeekerPostSummary(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String title,
    @Schema(requiredMode = REQUIRED) String regionCode,
    @Schema(requiredMode = REQUIRED) String regionName,
    @Schema(nullable = true) String workTypeCode,
    @Schema(nullable = true) String workTypeName,
    @Schema(requiredMode = REQUIRED) int desiredWage,
    @Schema(requiredMode = REQUIRED) WageType desiredWageType,
    @Schema(nullable = true) List<LocalDate> matchedDates,
    @Schema(requiredMode = REQUIRED) LocalDate firstAvailableDate,
    @Schema(requiredMode = REQUIRED) LocalDate lastAvailableDate,
    @Schema(requiredMode = REQUIRED) int availableDayCount,
    @Schema(requiredMode = REQUIRED) SeekerPostStatus status,
    @Schema(requiredMode = REQUIRED) boolean inProgress,
    @Schema(requiredMode = REQUIRED) SeekerSummary seeker,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(nullable = true) String hiddenReason,
    @Schema(nullable = true) OffsetDateTime blindedAt) {}
