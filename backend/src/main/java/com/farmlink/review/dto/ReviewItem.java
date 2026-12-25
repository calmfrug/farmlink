package com.farmlink.review.dto;

import java.time.OffsetDateTime;

public record ReviewItem(
    Long id,
    Long reviewerId,
    String reviewerName,
    int rating,
    String comment,
    OffsetDateTime createdAt) {}
