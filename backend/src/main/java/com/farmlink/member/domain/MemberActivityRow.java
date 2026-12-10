package com.farmlink.member.domain;

import com.farmlink.common.rating.RatingAverage;
import com.farmlink.member.dto.MemberActivity;

public record MemberActivityRow(
    int postedCount,
    int openPostCount,
    int unpaidSettlementAsPosterCount,
    long unpaidSettlementAsPosterAmount,
    int appliedCount,
    int acceptedWorkCount,
    long ratingSum,
    int reviewCount,
    int completedAsWorker,
    int completedAsPoster,
    int noShowDays90d,
    int reportsReceivedCount,
    int reportsFiledCount,
    int activeBlockCount) {

  public MemberActivity toActivity() {
    return new MemberActivity(
        postedCount,
        openPostCount,
        completedAsPoster,
        unpaidSettlementAsPosterCount,
        unpaidSettlementAsPosterAmount,
        appliedCount,
        acceptedWorkCount,
        completedAsWorker,
        noShowDays90d,
        RatingAverage.of(ratingSum, reviewCount),
        reviewCount,
        reportsReceivedCount,
        reportsFiledCount,
        activeBlockCount);
  }
}
