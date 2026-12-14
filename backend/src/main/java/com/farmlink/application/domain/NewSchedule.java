package com.farmlink.application.domain;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public record NewSchedule(LocalDate workDate, String checkinCode) {

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int CHECKIN_CODE_BOUND = 1_000_000;

  public static List<NewSchedule> forDates(Collection<LocalDate> workDates) {
    return workDates.stream()
        .map(workDate ->
            new NewSchedule(workDate, "%06d".formatted(RANDOM.nextInt(CHECKIN_CODE_BOUND))))
        .toList();
  }
}
