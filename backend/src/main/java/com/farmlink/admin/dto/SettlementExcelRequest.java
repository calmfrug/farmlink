package com.farmlink.admin.dto;

import com.farmlink.common.validation.DatePeriod;
import com.farmlink.common.validation.ValidPeriod;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@ValidPeriod(limitDays = false)
public record SettlementExcelRequest(
    @NotNull(message = ExcelInputRules.REQUIRED) LocalDate from,
    @NotNull(message = ExcelInputRules.REQUIRED) LocalDate to)
    implements DatePeriod {}
