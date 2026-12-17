package com.farmlink.seeker.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record FavoriteState(
    @Schema(requiredMode = REQUIRED) boolean eligible,
    @Schema(requiredMode = REQUIRED) boolean favorited) {}
