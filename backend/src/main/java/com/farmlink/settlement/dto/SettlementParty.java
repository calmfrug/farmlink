package com.farmlink.settlement.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record SettlementParty(
    @Schema(requiredMode = REQUIRED) Long id, @Schema(requiredMode = REQUIRED) String name) {}
