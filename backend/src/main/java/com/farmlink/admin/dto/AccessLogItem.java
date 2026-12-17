package com.farmlink.admin.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.admin.domain.AccessAction;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record AccessLogItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) Long adminId,
    @Schema(requiredMode = REQUIRED) String adminName,
    @Schema(requiredMode = REQUIRED) AccessAction action,
    @Schema(nullable = true) Long targetMemberId,
    @Schema(nullable = true) String summary,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt) {}
