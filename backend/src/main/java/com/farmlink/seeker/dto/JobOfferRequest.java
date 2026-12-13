package com.farmlink.seeker.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record JobOfferRequest(
    @NotNull(message = REQUIRED) Long jobPostId,
    @Size(
            max = SeekerPostInputRules.OFFER_MESSAGE_MAX,
            message = SeekerPostInputRules.OFFER_MESSAGE_MESSAGE)
        String message) {}
