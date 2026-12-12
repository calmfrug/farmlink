package com.farmlink.support;

import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;

public final class WorkScheduleFixture {

  public static final String CODE = "123456";

  private WorkScheduleFixture() {}

  public static void pending(
      JdbcTemplate jdbc, long applicationId, long workerId, LocalDate workDate) {
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date, checkin_code) VALUES (?, ?, ?, ?)",
        applicationId,
        workerId,
        workDate,
        CODE);
  }

  public static void attended(
      JdbcTemplate jdbc, long applicationId, long workerId, LocalDate workDate, String checkedBy) {
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checked_at,"
            + " checked_by, checkin_code) VALUES (?, ?, ?, 'ATTENDED', '2031-03-30 18:00:00', ?, ?)",
        applicationId,
        workerId,
        workDate,
        checkedBy,
        CODE);
  }

  public static void noShow(
      JdbcTemplate jdbc, long applicationId, long workerId, LocalDate workDate) {
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checked_at,"
            + " checked_by, checkin_code) VALUES (?, ?, ?, 'NO_SHOW', '2031-03-30 18:00:00',"
            + " 'POSTER', ?)",
        applicationId,
        workerId,
        workDate,
        CODE);
  }

  public static long idOf(JdbcTemplate jdbc, long applicationId, LocalDate workDate) {
    return jdbc.queryForObject(
        "SELECT id FROM work_schedule WHERE application_id = ? AND work_date = ?",
        Long.class,
        applicationId,
        workDate);
  }
}
