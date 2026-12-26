package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import org.apache.ibatis.annotations.AutomapConstructor;

public record DateSlot(
    @Schema(requiredMode = REQUIRED) LocalDate workDate,
    @Schema(requiredMode = REQUIRED) int acceptedCount,
    @Schema(requiredMode = REQUIRED) int remaining,
    @Schema(nullable = true) Integer pendingCount) {

  @AutomapConstructor
  public DateSlot(LocalDate workDate, int acceptedCount, int remaining) {
    this(workDate, acceptedCount, remaining, null);
  }

  public DateSlot withPendingCount(int count) {
    return new DateSlot(workDate, acceptedCount, remaining, count);
  }
}
