package com.farmlink.report.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record BlockItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) BlockMember memberA,
    @Schema(requiredMode = REQUIRED) BlockMember memberB,
    @Schema(nullable = true) Long reportId,
    @Schema(requiredMode = REQUIRED) String reason,
    @Schema(requiredMode = REQUIRED) BlockMember blockedBy,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(requiredMode = REQUIRED) boolean active,
    @Schema(nullable = true) OffsetDateTime releasedAt,
    @Schema(nullable = true) BlockMember releasedBy,
    @Schema(nullable = true) String releaseReason) {}
