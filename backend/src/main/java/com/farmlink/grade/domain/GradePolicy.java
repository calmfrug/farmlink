package com.farmlink.grade.domain;

import java.math.BigDecimal;

public record GradePolicy(
    String gradeCode, int minCompleted, BigDecimal minRating, Integer maxPenalty) {

  public boolean accepts(GradeStats stats) {
    return stats.completedCount() >= minCompleted
        && ratingPasses(stats)
        && (maxPenalty == null || stats.penalty() <= maxPenalty);
  }

  private boolean ratingPasses(GradeStats stats) {
    if (minRating == null || stats.reviewCount() == 0) {
      return true;
    }
    BigDecimal required = minRating.multiply(BigDecimal.valueOf(stats.reviewCount()));
    return BigDecimal.valueOf(stats.ratingSum()).compareTo(required) >= 0;
  }
}
