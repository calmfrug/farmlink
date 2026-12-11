package com.farmlink.admin.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@StatsPeriod
public record StatsRequest(
    @NotNull(message = StatsInputRules.REQUIRED) LocalDate from,
    @NotNull(message = StatsInputRules.REQUIRED) LocalDate to,
    String regionCode) {

  public StatsRequest {
    regionCode = regionCode == null || regionCode.isBlank() ? null : regionCode;
  }
}
