package com.farmlink.application.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record WorkSchedule(
    Long id,
    Long applicationId,
    Long workerId,
    LocalDate workDate,
    Attendance attendance,
    LocalDateTime checkedAt,
    CheckedBy checkedBy,
    LocalTime startTime,
    LocalDateTime checkinAt,
    CheckinType checkinType,
    String checkinCode,
    int checkinFailCount) {

  private static final int DISPUTE_DEADLINE_DAYS = 3;

  public static LocalDate disputeDeadline(LocalDate lastWorkDate) {
    return lastWorkDate.plusDays(DISPUTE_DEADLINE_DAYS);
  }

  public boolean reportedNoShow() {
    return attendance == Attendance.NO_SHOW && checkedBy == CheckedBy.POSTER && checkinAt != null;
  }

  public boolean disputable(LocalDate lastWorkDate, LocalDate today) {
    return reportedNoShow() && !today.isAfter(disputeDeadline(lastWorkDate));
  }

  public boolean reportedUnchecked(LocalDate today) {
    return attendance == Attendance.PENDING
        && checkinType == CheckinType.SELF
        && workDate.equals(today);
  }

  public boolean awaitingPoster(LocalDate today) {
    return attendance == Attendance.PENDING
        && checkinType != CheckinType.CODE
        && workDate.isBefore(today);
  }

  public WorkSchedule withAttendance(
      Attendance newAttendance, LocalDateTime newCheckedAt, CheckedBy newCheckedBy) {
    return new WorkSchedule(
        id,
        applicationId,
        workerId,
        workDate,
        newAttendance,
        newCheckedAt,
        newCheckedBy,
        startTime,
        checkinAt,
        checkinType,
        checkinCode,
        checkinFailCount);
  }
}
