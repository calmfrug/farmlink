package com.farmlink.notification.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.domain.OutboxStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record OutboxItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) Long notificationId,
    @Schema(requiredMode = REQUIRED) Long memberId,
    @Schema(requiredMode = REQUIRED) NotificationType type,
    @Schema(nullable = true) String message,
    @Schema(requiredMode = REQUIRED) OutboxStatus status,
    @Schema(requiredMode = REQUIRED) int attemptCount,
    @Schema(requiredMode = REQUIRED) OffsetDateTime sendAfter,
    @Schema(requiredMode = REQUIRED) OffsetDateTime nextAttemptAt,
    @Schema(nullable = true) String lastError,
    @Schema(nullable = true) OffsetDateTime sentAt,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt) {}
