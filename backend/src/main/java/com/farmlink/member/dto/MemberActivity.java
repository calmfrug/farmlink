package com.farmlink.member.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record MemberActivity(
    @Schema(requiredMode = REQUIRED) int postedCount,
    @Schema(requiredMode = REQUIRED) int openPostCount,
    @Schema(requiredMode = REQUIRED) int closedPostCount,
    @Schema(requiredMode = REQUIRED) int acceptedAsPosterCount,
    @Schema(requiredMode = REQUIRED) int completedAsPoster,
    @Schema(requiredMode = REQUIRED) int unpaidSettlementAsPosterCount,
    @Schema(requiredMode = REQUIRED) long unpaidSettlementAsPosterAmount,
    @Schema(requiredMode = REQUIRED) int appliedCount,
    @Schema(requiredMode = REQUIRED) int acceptedWorkCount,
    @Schema(requiredMode = REQUIRED) int completedAsWorker,
    @Schema(requiredMode = REQUIRED) int unpaidSettlementAsWorkerCount,
    @Schema(requiredMode = REQUIRED) long unpaidSettlementAsWorkerAmount,
    @Schema(requiredMode = REQUIRED) int noShowDays90d,
    @Schema(nullable = true) Double avgRating,
    @Schema(requiredMode = REQUIRED) int reviewCount,
    @Schema(requiredMode = REQUIRED) int reportsReceivedCount,
    @Schema(requiredMode = REQUIRED) int reportsFiledCount,
    @Schema(requiredMode = REQUIRED) int activeBlockCount) {}
