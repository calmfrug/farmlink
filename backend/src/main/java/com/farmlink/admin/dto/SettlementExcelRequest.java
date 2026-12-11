package com.farmlink.admin.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@SettlementExcelPeriod
public record SettlementExcelRequest(
    @NotNull(message = ExcelInputRules.REQUIRED) LocalDate from,
    @NotNull(message = ExcelInputRules.REQUIRED) LocalDate to) {}
