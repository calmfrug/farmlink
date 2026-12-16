package com.farmlink.notification.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record OutboxSummary(
    @Schema(requiredMode = REQUIRED) int pending,
    @Schema(requiredMode = REQUIRED) int sent,
    @Schema(requiredMode = REQUIRED) int skipped,
    @Schema(requiredMode = REQUIRED) int failed) {}
