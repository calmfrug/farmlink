package com.farmlink.support;

import java.time.LocalDateTime;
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
    return key.getKey().longValue();
  }

  public static long insertFinished(
      JdbcTemplate jdbc, long jobId, long applicantId, String status, LocalDateTime finishedAt) {
    long id = insert(jdbc, jobId, applicantId, status);
    jdbc.update("UPDATE job_application SET finished_at = ? WHERE id = ?", finishedAt, id);
    return id;
  }
}
