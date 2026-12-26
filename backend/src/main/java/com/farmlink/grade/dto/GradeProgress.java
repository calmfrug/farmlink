package com.farmlink.grade.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;

public record GradeProgress(
    @Schema(requiredMode = REQUIRED) String gradeCode,
    @Schema(requiredMode = REQUIRED) String gradeName,
    @Schema(nullable = true) LocalDate gradeLockedUntil,
    @Schema(requiredMode = REQUIRED) int completedCount,
    @Schema(nullable = true) BigDecimal avgRating,
    @Schema(requiredMode = REQUIRED) int penalty,
    @Schema(requiredMode = REQUIRED) GradeCriteria current,
    @Schema(nullable = true) GradeCriteria next,
    @Schema(nullable = true) NextMet nextMet) {

  public record NextMet(
      @Schema(requiredMode = REQUIRED) boolean completed,
      @Schema(requiredMode = REQUIRED) boolean rating,
      @Schema(requiredMode = REQUIRED) boolean penalty) {}
}
