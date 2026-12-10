package com.farmlink.member.dto;

import com.farmlink.member.domain.MemberStats;

public record MemberActivity(
    int postedCount,
    int openPostCount,
    int completedAsPoster,
    int unpaidSettlementAsPosterCount,
    long unpaidSettlementAsPosterAmount,
    int appliedCount,
    int acceptedWorkCount,
    int completedAsWorker,
    int noShowDays90d,
    Double avgRating,
    int reviewCount,
    int reportsReceivedCount,
    int reportsFiledCount,
    int activeBlockCount) {

  public MemberActivity withStats(MemberStats stats) {
    return new MemberActivity(
        postedCount,
        openPostCount,
        stats.completedAsPoster(),
        unpaidSettlementAsPosterCount,
        unpaidSettlementAsPosterAmount,
        appliedCount,
        acceptedWorkCount,
        stats.completedAsWorker(),
        stats.noShowCount90d(),
        stats.avgRating(),
        stats.reviewCount(),
        reportsReceivedCount,
        reportsFiledCount,
        activeBlockCount);
  }
}
