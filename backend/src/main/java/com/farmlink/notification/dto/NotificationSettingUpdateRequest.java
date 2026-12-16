package com.farmlink.notification.dto;

import jakarta.validation.constraints.NotNull;

public record NotificationSettingUpdateRequest(
    @NotNull(message = NotificationInputRules.REQUIRED) Boolean pushEnabled) {}
