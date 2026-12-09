package com.farmlink.support;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;

public final class SettlementFixture {

  private SettlementFixture() {}

  public static long insert(
      JdbcTemplate jdbc,
      long applicationId,
      long posterId,
      long workerId,
      int dailyWage,
      int workDays,
      String status) {
    jdbc.update(
        "INSERT INTO settlement (application_id, poster_id, worker_id, daily_wage, work_days,"
            + " amount, status, paid_at, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        applicationId,
        posterId,
        workerId,
        dailyWage,
        workDays,
        dailyWage * workDays,
        status,
        "PAID".equals(status) ? LocalDateTime.of(2031, 4, 2, 9, 0) : null,
        LocalDateTime.of(2031, 4, 1, 18, 0));
    return jdbc.queryForObject(
        "SELECT id FROM settlement WHERE application_id = ?", Long.class, applicationId);
  }
}
