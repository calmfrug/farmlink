package com.farmlink.support;

import java.time.LocalDate;
import java.time.LocalDateTime;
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

  public static void reportedNoShow(
      JdbcTemplate jdbc,
      long applicationId,
      long workerId,
      LocalDate workDate,
      String checkinType) {
    reportedNoShow(
        jdbc, applicationId, workerId, workDate, checkinType, LocalDateTime.of(2031, 4, 1, 10, 0));
  }

  public static void reportedNoShow(
      JdbcTemplate jdbc,
      long applicationId,
      long workerId,
      LocalDate workDate,
      String checkinType,
      LocalDateTime checkedAt) {
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checked_at,"
            + " checked_by, checkin_at, checkin_type, checkin_code) VALUES (?, ?, ?, 'NO_SHOW',"
            + " ?, 'POSTER', '2031-04-01 08:30:00', ?, ?)",
        applicationId,
        workerId,
        workDate,
        checkedAt,
        checkinType,
        CODE);
  }

  public static void reportedPending(
      JdbcTemplate jdbc,
      long applicationId,
      long workerId,
      LocalDate workDate,
      String checkinType) {
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date, checkin_at,"
            + " checkin_type, checkin_code) VALUES (?, ?, ?, '2031-04-01 08:30:00', ?, ?)",
        applicationId,
        workerId,
        workDate,
        checkinType,
        CODE);
  }

  public static void disputedSchedule(
      JdbcTemplate jdbc, long applicationId, long workerId, LocalDate workDate) {
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checked_at,"
            + " checked_by, checkin_at, checkin_type, checkin_code) VALUES (?, ?, ?, 'DISPUTED',"
            + " '2031-04-01 10:00:00', 'POSTER', '2031-04-01 08:30:00', 'SELF', ?)",
        applicationId,
        workerId,
        workDate,
        CODE);
  }

  public static void disputed(
      JdbcTemplate jdbc, long applicationId, long workerId, long posterId, LocalDate workDate) {
    disputedSchedule(jdbc, applicationId, workerId, workDate);
    jdbc.update(
        "INSERT INTO attendance_dispute (schedule_id, application_id, worker_id, poster_id,"
            + " reason, no_show_at, created_at) VALUES (?, ?, ?, ?, '출근했습니다.',"
            + " '2031-04-01 10:00:00', '2031-04-01 11:00:00')",
        idOf(jdbc, applicationId, workDate),
        applicationId,
        workerId,
        posterId);
  }
}
