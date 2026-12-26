package com.farmlink.common.code.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record CodeItem(
    @Schema(requiredMode = REQUIRED) String groupCode,
    @Schema(requiredMode = REQUIRED) String code,
    @Schema(requiredMode = REQUIRED) String codeName,
    @Schema(requiredMode = REQUIRED) int sortOrder,
    @Schema(
            requiredMode = REQUIRED,
            allowableValues = {"Y", "N"})
        String useYn) {}
