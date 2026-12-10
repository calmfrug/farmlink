package com.farmlink.support;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class ReportFixture {

  private ReportFixture() {}

  public static long insert(
      JdbcTemplate jdbc, long reporterId, long targetId, LocalDateTime createdAt) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO report (reporter_id, target_id, reason_type, content, created_at)"
                      + " VALUES (?, ?, 'NO_SHOW', '약속한 날에 나오지 않았습니다.', ?)",
                  new String[] {"id"});
          ps.setLong(1, reporterId);
          ps.setLong(2, targetId);
          ps.setObject(3, createdAt);
          return ps;
        },
        key);
    return key.getKey().longValue();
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
