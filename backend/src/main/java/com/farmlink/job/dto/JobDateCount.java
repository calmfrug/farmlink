package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

public record JobDateCount(
    @Schema(requiredMode = REQUIRED) LocalDate workDate,
    @Schema(requiredMode = REQUIRED) int count) {}
