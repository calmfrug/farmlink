package com.farmlink.common.code.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** API "공통 DTO"의 CodeItem. */
public record CodeItem(
    String groupCode,
    String code,
    String codeName,
    int sortOrder,
    @Schema(allowableValues = {"Y", "N"}) String useYn) {}
