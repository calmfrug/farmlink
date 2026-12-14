package com.farmlink.seeker.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.seeker.domain.OfferCanceledBy;
import com.farmlink.seeker.domain.OfferStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record JobOfferItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) OfferStatus status,
    @Schema(nullable = true) OfferCanceledBy canceledBy,
    @Schema(nullable = true) String message,
    @Schema(requiredMode = REQUIRED) OffsetDateTime offeredAt,
    @Schema(nullable = true) OffsetDateTime respondedAt,
    @Schema(nullable = true) OffsetDateTime canceledAt,
    @Schema(requiredMode = REQUIRED) Long seekerPostId,
    @Schema(nullable = true) Long applicationId,
    @Schema(requiredMode = REQUIRED) List<LocalDate> workDates,
    @Schema(requiredMode = REQUIRED) JobOfferJob job,
    @Schema(nullable = true) JobOfferPoster poster,
    @Schema(nullable = true) SeekerSummary worker,
    @Schema(requiredMode = REQUIRED) boolean acceptable) {}
