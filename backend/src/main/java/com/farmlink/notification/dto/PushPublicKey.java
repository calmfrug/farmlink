package com.farmlink.notification.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record PushPublicKey(@Schema(requiredMode = REQUIRED) String publicKey) {}
