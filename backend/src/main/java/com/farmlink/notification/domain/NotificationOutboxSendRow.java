package com.farmlink.notification.domain;

import java.time.LocalDateTime;

public record NotificationOutboxSendRow(
    Long id,
    Long notificationId,
    Long memberId,
    String status,
    int attemptCount,
    LocalDateTime sendAfter,
    String message,
    String memberStatus) {}
