package com.farmlink.member.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record MemberProfile(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(requiredMode = REQUIRED) String gradeCode,
    @Schema(requiredMode = REQUIRED) String gradeName,
    @Schema(nullable = true) Double avgRating,
    @Schema(requiredMode = REQUIRED) int reviewCount,
    @Schema(requiredMode = REQUIRED) int completedCount,
    @Schema(requiredMode = REQUIRED) int noShowCount90d) {}
