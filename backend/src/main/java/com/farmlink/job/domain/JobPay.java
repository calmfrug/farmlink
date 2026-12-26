package com.farmlink.job.domain;

import java.time.Duration;
import java.time.LocalTime;

public final class JobPay {

  private static final int MINUTES_PER_HOUR = 60;

  private JobPay() {}

  public static Integer workMinutes(LocalTime startTime, LocalTime endTime, int restMinutes) {
    return endTime == null
        ? null
        : (int) Duration.between(startTime, endTime).toMinutes() - restMinutes;
  }

  public static int dailyWage(int hourlyWage, int workMinutes) {
    return Math.ceilDiv(hourlyWage * workMinutes, MINUTES_PER_HOUR);
  }
}
