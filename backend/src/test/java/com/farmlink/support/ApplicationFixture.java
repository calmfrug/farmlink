package com.farmlink.support;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class ApplicationFixture {

  private static final LocalDateTime APPLIED_AT = LocalDateTime.of(2031, 3, 20, 9, 0);

  private ApplicationFixture() {}

  public static long insert(JdbcTemplate jdbc, long jobId, long applicantId, String status) {
    return insert(jdbc, jobId, applicantId, status, APPLIED_AT);
  }

  public static long insert(
      JdbcTemplate jdbc, long jobId, long applicantId, String status, LocalDateTime appliedAt) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO job_application (job_post_id, applicant_id, status, canceled_by,"
                      + " applied_at) VALUES (?, ?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, jobId);
          ps.setLong(2, applicantId);
          ps.setString(3, status);
          ps.setString(4, "CANCELED".equals(status) ? "APPLICANT" : null);
          ps.setObject(5, appliedAt);
          return ps;
        },
        key);
    long id = key.getKey().longValue();
    jdbc.update(
        "INSERT INTO job_application_date (application_id, work_date)"
            + " SELECT ?, work_date FROM job_post_date WHERE job_post_id = ?",
        id,
        jobId);
    return id;
  }

  public static long insert(
      JdbcTemplate jdbc, long jobId, long applicantId, String status, List<LocalDate> workDates) {
    return insert(jdbc, jobId, applicantId, status, APPLIED_AT, workDates);
  }

  public static long insert(
      JdbcTemplate jdbc,
      long jobId,
      long applicantId,
      String status,
      LocalDateTime appliedAt,
      List<LocalDate> workDates) {
    long id = insert(jdbc, jobId, applicantId, status, appliedAt);
    jdbc.update("DELETE FROM job_application_date WHERE application_id = ?", id);
    for (LocalDate workDate : workDates) {
      jdbc.update(
          "INSERT INTO job_application_date (application_id, work_date) VALUES (?, ?)",
          id,
          workDate);
    }
    return id;
  }

  public static String applyBody(JdbcTemplate jdbc, long jobId) {
    List<String> dates =
        jdbc.queryForList(
            "SELECT work_date FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
            String.class,
            jobId);
    return "{\"workDates\":[%s]}"
        .formatted(String.join(",", dates.stream().map(d -> "\"" + d + "\"").toList()));
  }

  public static long insertFinished(
      JdbcTemplate jdbc, long jobId, long applicantId, String status, LocalDateTime finishedAt) {
    long id = insert(jdbc, jobId, applicantId, status);
    jdbc.update("UPDATE job_application SET finished_at = ? WHERE id = ?", finishedAt, id);
    return id;
  }
}
