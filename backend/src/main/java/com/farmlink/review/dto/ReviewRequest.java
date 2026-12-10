package com.farmlink.review.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewRequest(
    @NotNull(message = ReviewInputRules.RATING_MESSAGE)
        @Min(value = ReviewInputRules.RATING_MIN, message = ReviewInputRules.RATING_MESSAGE)
        @Max(value = ReviewInputRules.RATING_MAX, message = ReviewInputRules.RATING_MESSAGE)
        Integer rating,
    @Size(max = ReviewInputRules.COMMENT_MAX, message = ReviewInputRules.COMMENT_MESSAGE)
        String comment) {}
