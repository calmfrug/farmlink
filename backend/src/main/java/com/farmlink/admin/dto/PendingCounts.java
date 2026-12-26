package com.farmlink.admin.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record PendingCounts(
    @Schema(requiredMode = REQUIRED) PendingCount reports,
    @Schema(requiredMode = REQUIRED) PendingCount disputes,
    @Schema(requiredMode = REQUIRED) PendingCount passwordResets,
    @Schema(requiredMode = REQUIRED) PendingCount blindedJobs,
    @Schema(requiredMode = REQUIRED) PendingCount blindedSeekerPosts) {}
