package com.farmlink.member.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.member.domain.MemberHistoryAction;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.Map;

public record MemberHistoryItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) Long adminId,
    @Schema(requiredMode = REQUIRED) String adminName,
    @Schema(requiredMode = REQUIRED) MemberHistoryAction action,
    @Schema(nullable = true) Map<String, Object> changes,
    @Schema(requiredMode = REQUIRED) String reason,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt) {}
