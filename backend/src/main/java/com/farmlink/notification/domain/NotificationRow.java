package com.farmlink.notification.domain;

import java.time.LocalDateTime;

public record NotificationRow(
    Long id,
    Long memberId,
    NotificationType type,
    String message,
    Long jobPostId,
    Long applicationId,
    LocalDateTime readAt,
    LocalDateTime createdAt) {}
