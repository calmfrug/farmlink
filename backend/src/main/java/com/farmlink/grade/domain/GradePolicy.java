package com.farmlink.grade.domain;

import java.math.BigDecimal;

public record GradePolicy(
    String gradeCode,
    String gradeName,
    int sortOrder,
    int minCompleted,
    BigDecimal minRating,
    Integer maxPenalty) {

  public boolean accepts(GradeStats stats) {
    return completedPasses(stats) && ratingPasses(stats) && penaltyPasses(stats);
  }

  public boolean completedPasses(GradeStats stats) {
    return stats.completedCount() >= minCompleted;
  }

  public boolean ratingPasses(GradeStats stats) {
    if (minRating == null || stats.reviewCount() == 0) {
      return true;
    }
    BigDecimal required = minRating.multiply(BigDecimal.valueOf(stats.reviewCount()));
    return BigDecimal.valueOf(stats.ratingSum()).compareTo(required) >= 0;
  }

  public boolean penaltyPasses(GradeStats stats) {
    return maxPenalty == null || stats.penalty() <= maxPenalty;
  }
}
