package com.farmlink.support;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class BlockFixture {

  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  private BlockFixture() {}

  public static long active(JdbcTemplate jdbc, long aId, long bId, long adminId) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO member_block (member_low_id, member_high_id, reason, blocked_by,"
                      + " created_at) VALUES (?, ?, '거래 중 폭언이 있었습니다.', ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, Math.min(aId, bId));
          ps.setLong(2, Math.max(aId, bId));
          ps.setLong(3, adminId);
          ps.setObject(4, CREATED_AT);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  public static long released(JdbcTemplate jdbc, long aId, long bId, long adminId) {
    long id = active(jdbc, aId, bId, adminId);
    jdbc.update(
        "UPDATE member_block SET released_at = ?, released_by = ?, release_reason = ?"
            + " WHERE id = ?",
        CREATED_AT.plusDays(1),
        adminId,
        "오해가 풀렸습니다.",
        id);
    return id;
  }
}
