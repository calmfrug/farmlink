package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ApplicationAppliedAtIndexMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[APP-07] V22까지 적용한 DB에 V23을 적용하면 기존 지원 행은 그대로이고 job_application에 (status, applied_at) 인덱스가 생긴다")
  void addsStatusAppliedAtIndex() {
    String url = recreateDatabase("farmlink_v23");
    flyway(url, "22").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    long poster = member(jdbc, "v23-poster@farm.com");
    long worker = member(jdbc, "v23-worker@farm.com");
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address,"
            + " start_time, end_time, headcount, daily_wage, first_work_date, last_work_date,"
            + " status, created_at, updated_at) VALUES (?, '사과 수확', '47', 'APPLE', 'HARVEST',"
            + " '경북 안동시', '08:00', '17:00', 2, 120000, '2031-04-01', '2031-04-01', 'OPEN',"
            + " NOW(), NOW())",
        poster);
    long job = jdbc.queryForObject("SELECT MAX(id) FROM job_post", Long.class);
    jdbc.update(
        "INSERT INTO job_application (job_post_id, applicant_id, status, applied_at) VALUES (?, ?,"
            + " 'APPLIED', '2031-03-20 09:00:00')",
        job,
        worker);
    Map<String, Object> before = jdbc.queryForMap("SELECT * FROM job_application");

    flyway(url, "23").migrate();

    assertThat(jdbc.queryForMap("SELECT * FROM job_application")).isEqualTo(before);
    assertThat(
            jdbc.queryForList(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) FROM"
                    + " information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND"
                    + " TABLE_NAME = 'job_application' GROUP BY INDEX_NAME",
                String.class))
        .contains("status,applied_at");
  }

  private static long member(JdbcTemplate jdbc, String email) {
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES (?, 'x', '김농부', '010-1234-5678', 'USER',"
            + " 'ACTIVE', 'SPROUT', NOW(), NOW())",
        email);
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
