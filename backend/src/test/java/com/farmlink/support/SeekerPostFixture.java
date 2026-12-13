package com.farmlink.support;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class SeekerPostFixture {

  private SeekerPostFixture() {}

  public static long insert(
      JdbcTemplate jdbc,
      long memberId,
      String status,
      LocalDateTime createdAt,
      List<LocalDate> dates) {
    return insert(jdbc, memberId, status, createdAt, dates, "47", "HARVEST", 120000);
  }

  public static long insert(
      JdbcTemplate jdbc,
      long memberId,
      String status,
      LocalDateTime createdAt,
      List<LocalDate> dates,
      String regionCode,
      String workTypeCode,
      int desiredWage) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    LocalDate first = dates.stream().min(LocalDate::compareTo).orElseThrow();
    LocalDate last = dates.stream().max(LocalDate::compareTo).orElseThrow();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO seeker_post (member_id, title, region_code, work_type_code,"
                      + " desired_wage, intro, first_available_date, last_available_date, status,"
                      + " created_at, updated_at) VALUES (?, '주말 사과 수확 가능해요', ?, ?,"
                      + " ?, '사과 수확 경험이 3년 있어요.', ?, ?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, memberId);
          ps.setString(2, regionCode);
          ps.setString(3, workTypeCode);
          ps.setInt(4, desiredWage);
          ps.setObject(5, first);
          ps.setObject(6, last);
          ps.setString(7, status);
          ps.setObject(8, createdAt);
          ps.setObject(9, createdAt);
          return ps;
        },
        key);
    long id = key.getKey().longValue();
    for (LocalDate date : dates) {
      jdbc.update(
          "INSERT INTO seeker_post_date (seeker_post_id, available_date) VALUES (?, ?)", id, date);
    }
    return id;
  }
}
