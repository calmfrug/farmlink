package com.farmlink.support;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class JobOfferFixture {

  private static final LocalDateTime OFFERED_AT = LocalDateTime.of(2031, 3, 5, 9, 0);

  private JobOfferFixture() {}

  public static long insert(
      JdbcTemplate jdbc,
      long jobId,
      Long seekerPostId,
      long posterId,
      long workerId,
      String status) {
    return insert(jdbc, jobId, seekerPostId, posterId, workerId, status, OFFERED_AT, null);
  }

  public static long insert(
      JdbcTemplate jdbc,
      long jobId,
      Long seekerPostId,
      long posterId,
      long workerId,
      String status,
      LocalDateTime offeredAt,
      Long applicationId) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO job_offer (job_post_id, seeker_post_id, poster_id, worker_id,"
                      + " status, canceled_by, message, application_id, offered_at, responded_at,"
                      + " canceled_at) VALUES (?, ?, ?, ?, ?, ?, '함께 일해 주세요.', ?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, jobId);
          ps.setObject(2, seekerPostId);
          ps.setLong(3, posterId);
          ps.setLong(4, workerId);
          ps.setString(5, status);
          ps.setString(6, "CANCELED".equals(status) ? "POSTER" : null);
          ps.setObject(7, applicationId);
          ps.setObject(8, offeredAt);
          boolean responded = "ACCEPTED".equals(status) || "DECLINED".equals(status);
          ps.setObject(9, responded ? offeredAt.plusHours(1) : null);
          ps.setObject(10, "CANCELED".equals(status) ? offeredAt.plusHours(1) : null);
          return ps;
        },
        key);
    long id = key.getKey().longValue();
    jdbc.update(
        "INSERT INTO job_offer_date (offer_id, work_date)"
            + " SELECT ?, work_date FROM job_post_date WHERE job_post_id = ?",
        id,
        jobId);
    return id;
  }

  public static long insert(
      JdbcTemplate jdbc,
      long jobId,
      Long seekerPostId,
      long posterId,
      long workerId,
      String status,
      List<LocalDate> workDates) {
    long id = insert(jdbc, jobId, seekerPostId, posterId, workerId, status);
    jdbc.update("DELETE FROM job_offer_date WHERE offer_id = ?", id);
    for (LocalDate workDate : workDates) {
      jdbc.update("INSERT INTO job_offer_date (offer_id, work_date) VALUES (?, ?)", id, workDate);
    }
    return id;
  }
}
