package com.farmlink.seeker.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.member.domain.MemberStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record FavoriteWorkerItem(
    @Schema(requiredMode = REQUIRED) SeekerSummary worker,
    @Schema(requiredMode = REQUIRED) MemberStatus workerStatus,
    @Schema(requiredMode = REQUIRED) boolean offerable,
    @Schema(requiredMode = REQUIRED) int togetherCount,
    @Schema(requiredMode = REQUIRED) LocalDate lastWorkedOn,
    @Schema(requiredMode = REQUIRED) OffsetDateTime favoritedAt) {}
