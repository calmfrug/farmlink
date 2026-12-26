package com.farmlink.review.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record ReviewItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String reviewerName,
    @Schema(requiredMode = REQUIRED) int rating,
    @Schema(nullable = true) String comment,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt) {}
