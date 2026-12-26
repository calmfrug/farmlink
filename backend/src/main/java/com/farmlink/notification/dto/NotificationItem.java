package com.farmlink.notification.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.notification.domain.NotificationType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record NotificationItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) NotificationType type,
    @Schema(requiredMode = REQUIRED) String message,
    @Schema(nullable = true) Long jobPostId,
    @Schema(nullable = true) Long applicationId,
    @Schema(requiredMode = REQUIRED) boolean read,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt) {}
