package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record JobQuestionAsker(
    @Schema(requiredMode = REQUIRED) Long id, @Schema(requiredMode = REQUIRED) String name) {}
