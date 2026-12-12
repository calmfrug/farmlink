package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.application.domain.ApplicationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

public record MyApplicationRef(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) ApplicationStatus status) {}
