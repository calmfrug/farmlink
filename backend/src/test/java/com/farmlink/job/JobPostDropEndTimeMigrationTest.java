package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JobPostDropEndTimeMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName("[JOB-01] V26까지 적용한 DB에 공고 행이 있을 때 V27을 적용하면 end_time 컬럼이 없고 start_time은 그대로다")
  void dropsEndTimeAndKeepsStartTime() {
    String url = recreateDatabase("farmlink_v27");
    flyway(url, "26").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v27@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long poster = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code,"
            + " address, start_time, end_time, headcount, daily_wage, first_work_date,"
            + " last_work_date, status, created_at, updated_at) VALUES (?, '사과 수확', '47',"
            + " 'APPLE', 'HARVEST', '경북 안동시', '08:30', '17:00', 2, 120000, '2031-04-01',"
            + " '2031-04-01', 'OPEN', NOW(), NOW())",
        poster);

    flyway(url, "27").migrate();

    List<String> columns =
        jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns"
                + " WHERE table_schema = DATABASE() AND table_name = 'job_post'",
            String.class);
    assertThat(columns).doesNotContain("end_time").contains("start_time");
    assertThat(
            jdbc.queryForObject(
                "SELECT TIME_FORMAT(start_time, '%H:%i') FROM job_post", String.class))
        .isEqualTo("08:30");
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
