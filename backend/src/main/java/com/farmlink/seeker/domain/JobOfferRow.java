package com.farmlink.seeker.domain;

import com.farmlink.job.domain.JobStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record JobOfferRow(
    Long id,
    OfferStatus status,
    OfferCanceledBy canceledBy,
    String message,
    LocalDateTime offeredAt,
    LocalDateTime respondedAt,
    LocalDateTime canceledAt,
    Long seekerPostId,
    Long applicationId,
    Long jobId,
    String jobTitle,
    JobStatus jobStatus,
    String regionCode,
    String regionName,
    LocalDate firstWorkDate,
    LocalDate lastWorkDate,
    String workDates,
    int dailyWage,
    Integer hourlyWage,
    LocalTime startTime,
    LocalTime endTime,
    int restMinutes,
    int headcount,
    int remainingHeadcount,
    String offerDates,
    int fullOfferDateCount,
    Long partyId,
    String partyName,
    String partyGradeCode,
    long partyRatingSum,
    int partyReviewCount,
    int partyCompletedCount,
    int partyNoShowCount90d) {}
