package com.farmlink.settlement.domain;

import com.farmlink.job.domain.JobPay;
import java.time.LocalTime;

public record SettlementSource(
    Long applicationId,
    Long posterId,
    Long workerId,
    int dailyWage,
    Integer hourlyWage,
    LocalTime startTime,
    LocalTime endTime,
    int restMinutes,
    int workDays) {

  public int amount() {
    return dailyWage * workDays;
  }

  public Integer workMinutes() {
    return hourlyWage == null ? null : JobPay.workMinutes(startTime, endTime, restMinutes);
  }
}
