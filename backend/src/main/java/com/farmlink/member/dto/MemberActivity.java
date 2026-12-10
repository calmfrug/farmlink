package com.farmlink.member.dto;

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
    int activeBlockCount) {}
