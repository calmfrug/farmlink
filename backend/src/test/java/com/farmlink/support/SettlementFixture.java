package com.farmlink.support;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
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

  public static void insertMany(
      JdbcTemplate jdbc,
      long jobId,
      long posterId,
      long workerId,
      int count,
      LocalDateTime createdAt) {
    int chunk = 1000;
    for (int start = 0; start < count; start += chunk) {
      int size = Math.min(chunk, count - start);
      jdbc.update(
          "INSERT INTO job_application (job_post_id, applicant_id, status, applied_at) VALUES "
              + String.join(", ", Collections.nCopies(size, "(?, ?, 'COMPLETED', ?)")),
          Collections.nCopies(size, new Object[] {jobId, workerId, createdAt}).stream()
              .flatMap(Arrays::stream)
              .toArray());
    }
    jdbc.update(
        "INSERT INTO job_application_date (application_id, work_date)"
            + " SELECT a.id, d.work_date FROM job_application a"
            + " JOIN job_post_date d ON d.job_post_id = a.job_post_id"
            + " WHERE a.job_post_id = ? AND NOT EXISTS ("
            + "SELECT 1 FROM job_application_date x WHERE x.application_id = a.id)",
        jobId);
    jdbc.update(
        "INSERT INTO settlement (application_id, poster_id, worker_id, daily_wage, work_days,"
            + " amount, status, created_at)"
            + " SELECT a.id, ?, ?, 100000, 1, 100000, 'UNPAID', ? FROM job_application a"
            + " WHERE a.job_post_id = ?"
            + " AND NOT EXISTS (SELECT 1 FROM settlement WHERE application_id = a.id)",
        posterId,
        workerId,
        createdAt,
        jobId);
  }
}
