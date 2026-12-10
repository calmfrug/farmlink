package com.farmlink.support;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class ReviewFixture {

  private ReviewFixture() {}

  public static long insert(
      JdbcTemplate jdbc,
      long applicationId,
      long reviewerId,
      long revieweeId,
      int rating,
      LocalDateTime createdAt) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO review (application_id, reviewer_id, reviewee_id, rating, comment,"
                      + " created_at) VALUES (?, ?, ?, ?, '좋았습니다.', ?)",
                  new String[] {"id"});
          ps.setLong(1, applicationId);
          ps.setLong(2, reviewerId);
          ps.setLong(3, revieweeId);
          ps.setInt(4, rating);
          ps.setObject(5, createdAt);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }
}
