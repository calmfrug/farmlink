package com.farmlink.settlement.domain;

public record SettlementInsert(
    Long applicationId, Long posterId, Long workerId, int dailyWage, int workDays, int amount) {

  public static SettlementInsert of(SettlementSource source) {
    return new SettlementInsert(
        source.applicationId(),
        source.posterId(),
        source.workerId(),
        source.dailyWage(),
        source.workDays(),
        source.amount());
  }
}
