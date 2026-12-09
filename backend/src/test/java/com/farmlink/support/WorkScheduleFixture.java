package com.farmlink.support;

import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;

public final class WorkScheduleFixture {

  private WorkScheduleFixture() {}

  public static void pending(
      JdbcTemplate jdbc, long applicationId, long workerId, LocalDate workDate) {
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date) VALUES (?, ?, ?)",
        applicationId,
        workerId,
        workDate);
  }

  public static void attended(
      JdbcTemplate jdbc, long applicationId, long workerId, LocalDate workDate, String checkedBy) {
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checked_at,"
            + " checked_by) VALUES (?, ?, ?, 'ATTENDED', '2031-03-30 18:00:00', ?)",
        applicationId,
        workerId,
        workDate,
        checkedBy);
  }
}
