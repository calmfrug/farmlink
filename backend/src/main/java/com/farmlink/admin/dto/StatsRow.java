package com.farmlink.admin.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record StatsRow(
    @Schema(requiredMode = REQUIRED) String month,
    @Schema(requiredMode = REQUIRED) String regionCode,
    @Schema(requiredMode = REQUIRED) String regionName,
    @Schema(requiredMode = REQUIRED) int postedCount,
    @Schema(requiredMode = REQUIRED) int headcountSum,
    @Schema(requiredMode = REQUIRED) int acceptedCount,
    @Schema(requiredMode = REQUIRED) double matchRate,
    @Schema(requiredMode = REQUIRED) int applicationCount,
    @Schema(requiredMode = REQUIRED) long settlementAmount) {}
