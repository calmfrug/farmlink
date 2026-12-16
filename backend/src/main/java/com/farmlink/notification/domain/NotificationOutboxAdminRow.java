package com.farmlink.notification.domain;

import java.time.LocalDateTime;

public record NotificationOutboxAdminRow(
    Long id,
    Long notificationId,
    Long memberId,
    NotificationType type,
    String message,
    OutboxStatus status,
    int attemptCount,
    LocalDateTime sendAfter,
    LocalDateTime nextAttemptAt,
    String lastError,
    LocalDateTime sentAt,
    LocalDateTime createdAt) {}
