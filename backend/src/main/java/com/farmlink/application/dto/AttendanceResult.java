package com.farmlink.application.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.application.domain.ApplicationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

public record AttendanceResult(
    @Schema(requiredMode = REQUIRED) ScheduleItem schedule,
    @Schema(requiredMode = REQUIRED) AttendanceApplicationStatus applicationStatus,
    @Schema(nullable = true) Long settlementId) {

  public enum AttendanceApplicationStatus {
    ACCEPTED,
    COMPLETED,
    NO_SHOW;

    public static AttendanceApplicationStatus from(ApplicationStatus status) {
      return valueOf(status.name());
    }
  }
}
