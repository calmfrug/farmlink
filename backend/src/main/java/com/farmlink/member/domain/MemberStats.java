package com.farmlink.member.domain;

import com.farmlink.common.rating.RatingAverage;

public record MemberStats(
    long ratingSum,
    int reviewCount,
    int completedAsWorker,
    int completedAsPoster,
    int noShowCount90d) {

  public Double avgRating() {
    return RatingAverage.of(ratingSum, reviewCount);
  }

  public int completedCount() {
    return completedAsWorker + completedAsPoster;
  }
}
