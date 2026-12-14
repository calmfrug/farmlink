package com.farmlink.support;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class ReportFixture {

  private ReportFixture() {}

  public static long insert(
      JdbcTemplate jdbc, long reporterId, long targetId, LocalDateTime createdAt) {
    return insert(jdbc, reporterId, targetId, "NO_SHOW", null, null, createdAt);
  }

  public static long insert(
      JdbcTemplate jdbc,
      long reporterId,
      long targetId,
      String reasonType,
      Long jobPostId,
      Long applicationId,
      LocalDateTime createdAt) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO report (reporter_id, target_id, job_post_id, application_id,"
                      + " reason_type, content, created_at)"
                      + " VALUES (?, ?, ?, ?, ?, '약속한 날에 나오지 않았습니다.', ?)",
                  new String[] {"id"});
          ps.setLong(1, reporterId);
          ps.setLong(2, targetId);
          ps.setObject(3, jobPostId);
          ps.setObject(4, applicationId);
          ps.setString(5, reasonType);
          ps.setObject(6, createdAt);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  public static long insertForSeekerPost(
      JdbcTemplate jdbc,
      long reporterId,
      long targetId,
      long seekerPostId,
      LocalDateTime createdAt) {
    long id = insert(jdbc, reporterId, targetId, createdAt);
    jdbc.update("UPDATE report SET seeker_post_id = ? WHERE id = ?", seekerPostId, id);
    return id;
  }

  public static long insertProcessed(
      JdbcTemplate jdbc,
      long reporterId,
      long targetId,
      String status,
      long adminId,
      LocalDateTime createdAt,
      LocalDateTime processedAt) {
    long id = insert(jdbc, reporterId, targetId, createdAt);
    jdbc.update(
        "UPDATE report SET status = ?, admin_id = ?, admin_comment = ?, processed_at = ?"
            + " WHERE id = ?",
        status,
        adminId,
        "사실을 확인했습니다.",
        processedAt,
        id);
    return id;
  }
}
