package com.farmlink.seeker.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record FavoriteWorkerRow(
    Long workerId,
    String workerName,
    String workerGradeCode,
    MemberStatus workerStatus,
    long workerRatingSum,
    int workerReviewCount,
    int workerCompletedCount,
    int workerNoShowCount90d,
    int togetherCount,
    LocalDate lastWorkedOn,
    LocalDateTime favoritedAt) {}
