package com.farmlink.grade.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.grade.domain.GradeChangeType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record GradeHistoryItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String beforeGrade,
    @Schema(requiredMode = REQUIRED) String afterGrade,
    @Schema(requiredMode = REQUIRED) GradeChangeType changeType,
    @Schema(nullable = true) String reason,
    @Schema(nullable = true) LocalDate lockedUntil,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt) {}
