package com.farmlink.support;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class JobFixture {

  private JobFixture() {}

  public static long insert(
      JdbcTemplate jdbc,
      long posterId,
      String status,
      LocalDateTime createdAt,
      List<LocalDate> workDates) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    LocalDate first = workDates.stream().min(LocalDate::compareTo).orElseThrow();
    LocalDate last = workDates.stream().max(LocalDate::compareTo).orElseThrow();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code,"
                      + " address, start_time, headcount, daily_wage, first_work_date,"
                      + " last_work_date, status, hidden_reason, cancel_reason, created_at,"
                      + " updated_at) VALUES (?, '사과 수확 일손', '47', 'FRUIT', 'HARVEST',"
                      + " '경북 안동시', '08:00', 3, 120000, ?, ?, ?, ?, ?, ?, ?)",
                  new String[] {"id"});
          ps.setLong(1, posterId);
          ps.setObject(2, first);
          ps.setObject(3, last);
          ps.setString(4, status);
          ps.setString(5, "HIDDEN".equals(status) ? "사진이 부족합니다." : null);
          ps.setString(6, "CANCELED".equals(status) ? "일정이 바뀌었습니다." : null);
          ps.setObject(7, createdAt);
          ps.setObject(8, createdAt);
          return ps;
        },
        key);
    long id = key.getKey().longValue();
    for (LocalDate date : workDates) {
      jdbc.update("INSERT INTO job_post_date (job_post_id, work_date) VALUES (?, ?)", id, date);
    }
    return id;
  }

  public static void setHourlyPay(
      JdbcTemplate jdbc,
      long jobId,
      int hourlyWage,
      String endTime,
      int restMinutes,
      int dailyWage) {
    jdbc.update(
        "UPDATE job_post SET hourly_wage = ?, end_time = ?, rest_minutes = ?, daily_wage = ?"
            + " WHERE id = ?",
        hourlyWage,
        endTime,
        restMinutes,
        dailyWage,
        jobId);
  }

  public static void setAcceptedCount(JdbcTemplate jdbc, long jobId, int count) {
    jdbc.update("UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ?", count, jobId);
  }

  public static void fill(JdbcTemplate jdbc, long jobId) {
    jdbc.update(
        "UPDATE job_post_date d JOIN job_post j ON j.id = d.job_post_id"
            + " SET d.accepted_count = j.headcount WHERE j.id = ?",
        jobId);
  }

  public static int acceptedCount(JdbcTemplate jdbc, long jobId) {
    return jdbc.queryForObject(
        "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?",
        Integer.class,
        jobId);
  }

  public static long insert(JdbcTemplate jdbc, long posterId, String status) {
    return insert(
        jdbc,
        posterId,
        status,
        LocalDateTime.of(2031, 3, 1, 9, 0),
        List.of(LocalDate.of(2031, 4, 1)));
  }

  public static long insertFile(JdbcTemplate jdbc, long jobId, String storedName) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO job_post_file (job_post_id, original_name, stored_name,"
                      + " content_type, size_bytes, created_at) VALUES (?, ?, ?, 'image/png', 100,"
                      + " NOW())",
                  new String[] {"id"});
          ps.setLong(1, jobId);
          ps.setString(2, storedName + ".png");
          ps.setString(3, storedName);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }
}
