package com.farmlink.application.dto;

import com.farmlink.application.domain.ApplicationStatus;

public record AttendanceResult(
    ScheduleItem schedule, AttendanceApplicationStatus applicationStatus, Long settlementId) {

  public enum AttendanceApplicationStatus {
    ACCEPTED,
    COMPLETED,
    NO_SHOW;

    public static AttendanceApplicationStatus from(ApplicationStatus status) {
      return valueOf(status.name());
    }
  }
}
