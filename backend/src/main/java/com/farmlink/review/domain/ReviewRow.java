package com.farmlink.review.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDateTime;

public record ReviewRow(
    Long id,
    Long applicationId,
    Long reviewerId,
    String reviewerName,
    MemberStatus reviewerStatus,
    int rating,
    String comment,
    LocalDateTime createdAt) {}
