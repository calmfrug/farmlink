package com.farmlink.review.dto;

import java.time.OffsetDateTime;

public record ReviewItem(
    Long id, String reviewerName, int rating, String comment, OffsetDateTime createdAt) {}
