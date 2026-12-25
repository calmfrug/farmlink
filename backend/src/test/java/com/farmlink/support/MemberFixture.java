package com.farmlink.support;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

public final class MemberFixture {

  public static final String PASSWORD = "farm1234";

  private MemberFixture() {}

  public static long insert(
      JdbcTemplate jdbc, PasswordEncoder encoder, String email, String memberType, String status) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    LocalDateTime now = LocalDateTime.of(2026, 12, 1, 9, 0);
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO member (email, password, name, phone, member_type, status,"
                      + " grade_code, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setString(1, email);
          ps.setString(2, encoder.encode(PASSWORD));
          ps.setString(3, "김농부");
          ps.setString(4, "010-1234-5678");
          ps.setString(5, memberType);
          ps.setString(6, status);
          ps.setString(7, "ADMIN".equals(memberType) ? null : "SPROUT");
          ps.setObject(8, now);
          ps.setObject(9, now);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  public static long insertCounterpart(JdbcTemplate jdbc, String email) {
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES (?, 'x', '김농부', '010-0000-0000', 'USER', 'ACTIVE',"
            + " 'SPROUT', '2026-12-01 09:00:00', '2026-12-01 09:00:00')",
        email);
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }

  public static void insertMany(JdbcTemplate jdbc, String emailPrefix, int count, String status) {
    int chunk = 1000;
    for (int start = 0; start < count; start += chunk) {
      List<String> values = new ArrayList<>();
      for (int i = start; i < Math.min(start + chunk, count); i++) {
        values.add(
            "('%s%d@farm.com', 'x', '대량회원', '010-0000-0000', 'USER', '%s', 'SPROUT',"
                    .formatted(emailPrefix, i, status)
                + " '2026-12-01 09:00:00', '2026-12-01 09:00:00')");
      }
      jdbc.update(
          "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
              + " created_at, updated_at) VALUES "
              + String.join(", ", values));
    }
  }
}
