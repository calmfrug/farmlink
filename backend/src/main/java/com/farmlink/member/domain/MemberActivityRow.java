package com.farmlink.member.domain;

import com.farmlink.common.rating.RatingAverage;
import com.farmlink.member.dto.MemberActivity;

public record MemberActivityRow(
    int postedCount,
    int openPostCount,
    int closedPostCount,
    int acceptedAsPosterCount,
    int unpaidSettlementAsPosterCount,
    long unpaidSettlementAsPosterAmount,
    int appliedCount,
    int acceptedWorkCount,
    long ratingSum,
    int reviewCount,
    int completedAsWorker,
    int unpaidSettlementAsWorkerCount,
    long unpaidSettlementAsWorkerAmount,
    int completedAsPoster,
    int noShowDays90d,
    int reportsReceivedCount,
    int reportsFiledCount,
    int activeBlockCount) {

  public MemberActivity toActivity() {
    return new MemberActivity(
        postedCount,
        openPostCount,
        closedPostCount,
        acceptedAsPosterCount,
        completedAsPoster,
        unpaidSettlementAsPosterCount,
        unpaidSettlementAsPosterAmount,
        appliedCount,
        acceptedWorkCount,
        completedAsWorker,
        unpaidSettlementAsWorkerCount,
        unpaidSettlementAsWorkerAmount,
        noShowDays90d,
        RatingAverage.of(ratingSum, reviewCount),
        reviewCount,
        reportsReceivedCount,
        reportsFiledCount,
        activeBlockCount);
  }
}
