package com.farmlink.admin.dto;

import com.farmlink.common.validation.DatePeriod;
import com.farmlink.common.validation.ValidPeriod;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@ValidPeriod
public record StatsRequest(
    @NotNull(message = StatsInputRules.REQUIRED) LocalDate from,
    @NotNull(message = StatsInputRules.REQUIRED) LocalDate to,
    String regionCode)
    implements DatePeriod {

  public StatsRequest {
    regionCode = regionCode == null || regionCode.isBlank() ? null : regionCode;
  }
}
