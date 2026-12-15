package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class PostBlindMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[RPT-08] V24까지 적용한 DB에 V25를 적용하면 기존 공고의 blinded_at·blind_cleared_at은 NULL이고 기존 알림의 job_post_id는 그대로이며 job_post_id가 NULL인 알림을 넣을 수 있다")
  void addsBlindColumnsAndAllowsNullNotificationJob() {
    String url = recreateDatabase("farmlink_v25");
    flyway(url, "24").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v25@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long poster = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code,"
            + " address, start_time, end_time, headcount, daily_wage, first_work_date,"
            + " last_work_date, status, created_at, updated_at) VALUES (?, '사과 수확', '47',"
            + " 'APPLE', 'HARVEST', '경북 안동시', '08:00', '17:00', 2, 120000, '2031-04-01',"
            + " '2031-04-01', 'OPEN', NOW(), NOW())",
        poster);
    long job = jdbc.queryForObject("SELECT MAX(id) FROM job_post", Long.class);
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, job_post_id, created_at)"
            + " VALUES (?, 'JOB_HIDDEN', '내림', ?, NOW())",
        poster,
        job);

    flyway(url, "25").migrate();

    assertThat(jdbc.queryForMap("SELECT blinded_at, blind_cleared_at FROM job_post"))
        .containsEntry("blinded_at", null)
        .containsEntry("blind_cleared_at", null);
    assertThat(jdbc.queryForObject("SELECT job_post_id FROM notification", Long.class))
        .isEqualTo(job);
    assertThat(
            jdbc.update(
                "INSERT INTO notification (member_id, type, message, job_post_id, created_at)"
                    + " VALUES (?, 'JOB_HIDDEN', '없음', NULL, NOW())",
                poster))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[RPT-08] V25까지 적용한 DB에 구직 글이 있을 때 V26을 적용하면 기존 행의 blinded_at·blind_cleared_at은 NULL이다")
  void addsSeekerPostBlindColumns() {
    String url = recreateDatabase("farmlink_v26");
    flyway(url, "25").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v26@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long member = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    jdbc.update(
        "INSERT INTO seeker_post (member_id, title, region_code, work_type_code, desired_wage,"
            + " first_available_date, last_available_date, status, created_at, updated_at)"
            + " VALUES (?, '주말 가능', '47', 'HARVEST', 120000, '2031-04-01', '2031-04-01',"
            + " 'OPEN', NOW(), NOW())",
        member);

    flyway(url, "26").migrate();

    assertThat(jdbc.queryForMap("SELECT blinded_at, blind_cleared_at FROM seeker_post"))
        .containsEntry("blinded_at", null)
        .containsEntry("blind_cleared_at", null);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
