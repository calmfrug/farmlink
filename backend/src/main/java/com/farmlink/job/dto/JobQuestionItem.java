package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record JobQuestionItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) Long jobPostId,
    @Schema(requiredMode = REQUIRED) JobQuestionAsker asker,
    @Schema(requiredMode = REQUIRED) String content,
    @Schema(nullable = true) String answer,
    @Schema(nullable = true) OffsetDateTime answeredAt,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(requiredMode = REQUIRED) boolean deletable) {}
