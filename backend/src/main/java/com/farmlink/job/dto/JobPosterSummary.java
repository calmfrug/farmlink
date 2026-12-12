package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record JobPosterSummary(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(nullable = true) String gradeCode,
    @Schema(nullable = true) Double avgRating,
    @Schema(requiredMode = REQUIRED) int completedCount) {}
