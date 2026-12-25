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

  private static final int NO_SHOW_DEADLINE_DAYS = 3;
  private static final int DISPUTE_DEADLINE_DAYS = 3;

  public static LocalDate noShowDeadline(LocalDate lastWorkDate) {
    return lastWorkDate.plusDays(NO_SHOW_DEADLINE_DAYS);
  }

  public static LocalDateTime disputableCheckedFrom(LocalDate today) {
    return today.minusDays(DISPUTE_DEADLINE_DAYS).atStartOfDay();
  }

  public boolean reportedNoShow() {
    return attendance == Attendance.NO_SHOW && checkedBy == CheckedBy.POSTER && checkinAt != null;
  }

  public boolean disputable(LocalDate today) {
    return reportedNoShow() && !checkedAt.isBefore(disputableCheckedFrom(today));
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

  public boolean removableFrom(LocalDate today) {
    boolean checkedInToday = checkinType == CheckinType.CODE && workDate.equals(today);
    return attendance == Attendance.PENDING && !workDate.isBefore(today) && !checkedInToday;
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
