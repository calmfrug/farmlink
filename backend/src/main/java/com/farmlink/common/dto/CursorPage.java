package com.farmlink.common.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record CursorPage<T>(
    @Schema(requiredMode = REQUIRED) List<T> content, @Schema(nullable = true) String nextCursor) {}
