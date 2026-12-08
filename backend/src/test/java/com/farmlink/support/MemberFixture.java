package com.farmlink.support;

import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 테스트 회원을 member 테이블에 직접 넣는다. 관리자는 등급이 없다. */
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
}
