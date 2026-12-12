package com.farmlink.support;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class JobQuestionFixture {

  private JobQuestionFixture() {}

  public static long insert(
      JdbcTemplate jdbc, long jobId, long askerId, String content, LocalDateTime createdAt) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO job_question (job_post_id, asker_id, content, created_at)"
                      + " VALUES (?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, jobId);
          ps.setLong(2, askerId);
          ps.setString(3, content);
          ps.setObject(4, createdAt);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  public static void answer(JdbcTemplate jdbc, long questionId, LocalDateTime answeredAt) {
    jdbc.update(
        "UPDATE job_question SET answer = ?, answered_at = ? WHERE id = ?",
        "네, 공터에 주차할 수 있습니다.",
        answeredAt,
        questionId);
  }
}
