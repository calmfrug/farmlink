package com.farmlink.admin.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record PendingCount(
    @Schema(requiredMode = REQUIRED) int count, @Schema(nullable = true) OffsetDateTime oldestAt) {}
