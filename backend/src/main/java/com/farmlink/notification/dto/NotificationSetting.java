package com.farmlink.notification.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record NotificationSetting(
    @Schema(requiredMode = REQUIRED) boolean pushEnabled,
    @Schema(requiredMode = REQUIRED) int subscriptionCount) {}
