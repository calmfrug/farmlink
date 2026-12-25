package com.farmlink.application.domain;

import java.time.LocalDate;

public record PendingSchedule(Long id, LocalDate workDate, CheckinType checkinType) {

  public boolean attendedBefore(LocalDate today) {
    return workDate.isBefore(today) || (workDate.isEqual(today) && checkinType == CheckinType.CODE);
  }
}
