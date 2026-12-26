package com.farmlink.common.security;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record CsrfTokenInfo(
    @Schema(requiredMode = REQUIRED) String token,
    @Schema(requiredMode = REQUIRED) String headerName) {}
