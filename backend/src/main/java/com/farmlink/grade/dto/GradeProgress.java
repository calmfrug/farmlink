package com.farmlink.grade.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;

public record GradeProgress(
    String gradeCode,
    String gradeName,
    @Schema(nullable = true) LocalDate gradeLockedUntil,
    int completedCount,
    @Schema(nullable = true) BigDecimal avgRating,
    int penalty,
    GradeCriteria current,
    @Schema(nullable = true) GradeCriteria next,
    @Schema(nullable = true) NextMet nextMet) {

  public record NextMet(boolean completed, boolean rating, boolean penalty) {}
}
