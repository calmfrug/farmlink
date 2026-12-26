package com.farmlink.notification.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record UnreadCount(@Schema(requiredMode = REQUIRED) long count) {}
