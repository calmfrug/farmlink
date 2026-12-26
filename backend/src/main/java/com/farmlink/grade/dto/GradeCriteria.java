package com.farmlink.grade.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.grade.domain.GradePolicy;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public record GradeCriteria(
    @Schema(requiredMode = REQUIRED) String gradeCode,
    @Schema(requiredMode = REQUIRED) String gradeName,
    @Schema(requiredMode = REQUIRED) int minCompleted,
    @Schema(nullable = true) BigDecimal minRating,
    @Schema(nullable = true) Integer maxPenalty) {

  public static GradeCriteria of(GradePolicy policy) {
    return new GradeCriteria(
        policy.gradeCode(),
        policy.gradeName(),
        policy.minCompleted(),
        policy.minRating(),
        policy.maxPenalty());
  }
}
