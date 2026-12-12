package com.farmlink.notification.dto;

import com.farmlink.notification.domain.NotificationType;
import java.time.OffsetDateTime;

public record NotificationItem(
    Long id,
    NotificationType type,
    String message,
    Long jobPostId,
    Long applicationId,
    boolean read,
    OffsetDateTime createdAt) {}
