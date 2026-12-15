package com.farmlink.notification.dto;

import com.farmlink.notification.domain.NotificationType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record NotificationItem(
    Long id,
    NotificationType type,
    String message,
    @Schema(nullable = true) Long jobPostId,
    Long applicationId,
    boolean read,
    OffsetDateTime createdAt) {}
