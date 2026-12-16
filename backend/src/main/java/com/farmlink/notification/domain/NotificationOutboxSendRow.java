package com.farmlink.notification.domain;

public record NotificationOutboxSendRow(
    Long id,
    Long notificationId,
    Long memberId,
    String status,
    int attemptCount,
    String message,
    String memberStatus) {}
