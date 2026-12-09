package com.farmlink.settlement.domain;

public record SettlementSource(
    Long applicationId, Long posterId, Long workerId, int dailyWage, int workDays) {

  public int amount() {
    return dailyWage * workDays;
  }
}
