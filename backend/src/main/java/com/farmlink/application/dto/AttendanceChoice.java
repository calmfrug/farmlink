package com.farmlink.application.dto;

import com.farmlink.application.domain.Attendance;

public enum AttendanceChoice {
  ATTENDED(Attendance.ATTENDED),
  NO_SHOW(Attendance.NO_SHOW);

  private final Attendance attendance;

  AttendanceChoice(Attendance attendance) {
    this.attendance = attendance;
  }

  public Attendance attendance() {
    return attendance;
  }
}
