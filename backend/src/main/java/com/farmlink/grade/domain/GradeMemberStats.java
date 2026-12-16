package com.farmlink.grade.domain;

public record GradeMemberStats(
    long memberId, long ratingSum, int reviewCount, int completedCount, int penalty) {

  public GradeStats stats() {
    return new GradeStats(ratingSum, reviewCount, completedCount, penalty);
  }
}
