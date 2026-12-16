package com.farmlink.notification.domain;

import java.time.LocalDateTime;

public record NotificationOutboxRow(
    Long notificationId,
    Long memberId,
    NotificationType type,
    LocalDateTime sendAfter,
    LocalDateTime createdAt) {}
