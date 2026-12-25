package com.farmlink.review.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDateTime;

public record ReviewRow(
    Long id,
    String reviewerName,
    MemberStatus reviewerStatus,
    int rating,
    String comment,
    LocalDateTime createdAt) {}
