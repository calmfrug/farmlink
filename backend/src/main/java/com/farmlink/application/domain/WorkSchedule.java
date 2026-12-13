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

  public boolean disputable(LocalDate lastWorkDate, LocalDate today) {
    return attendance == Attendance.NO_SHOW
        && checkedBy == CheckedBy.POSTER
        && checkinAt != null
        && !today.isAfter(lastWorkDate.plusDays(DISPUTE_DEADLINE_DAYS));
  }
}
