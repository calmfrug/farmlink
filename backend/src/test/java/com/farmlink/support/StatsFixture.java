package com.farmlink.support;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;

public final class StatsFixture {

  private StatsFixture() {}

  public static void reviewOfWorker(
      JdbcTemplate jdbc, long posterId, long workerId, int rating, LocalDateTime createdAt) {
    long jobId = JobFixture.insert(jdbc, posterId, "CLOSED");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "REJECTED");
    ReviewFixture.insert(jdbc, applicationId, posterId, workerId, rating, createdAt);
  }

  public static void reviewOfPoster(
      JdbcTemplate jdbc, long posterId, long workerId, int rating, LocalDateTime createdAt) {
    long jobId = JobFixture.insert(jdbc, posterId, "CLOSED");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "REJECTED");
    ReviewFixture.insert(jdbc, applicationId, workerId, posterId, rating, createdAt);
  }

  public static long completedApplication(
      JdbcTemplate jdbc, long jobId, long workerId, LocalDateTime finishedAt) {
    return ApplicationFixture.insertFinished(jdbc, jobId, workerId, "COMPLETED", finishedAt);
  }

  public static long noShowApplication(
      JdbcTemplate jdbc, long jobId, long workerId, LocalDateTime finishedAt) {
    return ApplicationFixture.insertFinished(jdbc, jobId, workerId, "NO_SHOW", finishedAt);
  }

  public static long completedJob(JdbcTemplate jdbc, long posterId, LocalDateTime completedAt) {
    long jobId = JobFixture.insert(jdbc, posterId, "COMPLETED");
    jdbc.update("UPDATE job_post SET completed_at = ? WHERE id = ?", completedAt, jobId);
    return jobId;
  }

  public static void noShowOn(JdbcTemplate jdbc, long posterId, long workerId, LocalDate workDate) {
    long jobId = JobFixture.insert(jdbc, posterId, "CLOSED");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "NO_SHOW");
    WorkScheduleFixture.noShow(jdbc, applicationId, workerId, workDate);
  }

  public static void autoAttendedOn(
      JdbcTemplate jdbc, long posterId, long workerId, LocalDate workDate) {
    long jobId = JobFixture.insert(jdbc, posterId, "CLOSED");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, workDate, "SYSTEM");
  }

  public static void dailyStat(
      JdbcTemplate jdbc,
      LocalDate statDate,
      String regionCode,
      int postedCount,
      int headcountSum,
      int acceptedCount,
      int applicationCount,
      long settlementAmount) {
    jdbc.update(
        "INSERT INTO daily_stat (stat_date, region_code, posted_count, headcount_sum,"
            + " accepted_count, application_count, settlement_amount)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?)",
        statDate,
        regionCode,
        postedCount,
        headcountSum,
        acceptedCount,
        applicationCount,
        settlementAmount);
  }
}
