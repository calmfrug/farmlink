package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JobPostHourlyWageMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[JOB-01] V62까지 적용한 DB에 공고 행이 있을 때 V63을 적용하면 그 공고는 end_time이 NULL이고 쉬는 시간이 0인 일당 공고다")
  void keepsExistingJobAsDailyWage() {
    String url = recreateDatabase("farmlink_v63");
    flyway(url, "62").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v63@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long poster = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code,"
            + " address, start_time, headcount, daily_wage, first_work_date,"
            + " last_work_date, status, created_at, updated_at) VALUES (?, '사과 수확', '47',"
            + " 'FRUIT', 'HARVEST', '경북 안동시', '08:30', 2, 120000, '2031-04-01',"
            + " '2031-04-01', 'OPEN', NOW(), NOW())",
        poster);

    flyway(url, "63").migrate();

    Map<String, Object> job =
        jdbc.queryForMap("SELECT end_time, rest_minutes, hourly_wage, daily_wage FROM job_post");
    assertThat(job)
        .containsEntry("end_time", null)
        .containsEntry("rest_minutes", 0)
        .containsEntry("hourly_wage", null)
        .containsEntry("daily_wage", 120000);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
