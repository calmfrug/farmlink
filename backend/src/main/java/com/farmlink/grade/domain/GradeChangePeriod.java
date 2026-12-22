package com.farmlink.grade.domain;

import java.time.LocalDate;

public record GradeChangePeriod(
    LocalDate lastTargetDate,
    LocalDate targetDate,
    LocalDate changedSince,
    LocalDate yearLeftFrom,
    LocalDate yearLeftBefore,
    LocalDate penaltyLeftFrom,
    LocalDate penaltyLeftBefore) {

  public static GradeChangePeriod between(
      LocalDate lastTargetDate, LocalDate targetDate, int yearDays, int penaltyDays) {
    return new GradeChangePeriod(
        lastTargetDate,
        targetDate,
        lastTargetDate.plusDays(1),
        lastTargetDate.minusDays(yearDays - 1),
        targetDate.minusDays(yearDays - 1),
        lastTargetDate.minusDays(penaltyDays - 1),
        targetDate.minusDays(penaltyDays - 1));
  }
}
