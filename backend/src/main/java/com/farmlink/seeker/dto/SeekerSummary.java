package com.farmlink.seeker.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record SeekerSummary(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(nullable = true) String gradeCode,
    @Schema(nullable = true) Double avgRating,
    @Schema(requiredMode = REQUIRED) int completedCount,
    @Schema(requiredMode = REQUIRED) int noShowCount90d) {}
