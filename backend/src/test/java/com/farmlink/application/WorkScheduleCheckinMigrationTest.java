package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class WorkScheduleCheckinMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[APP-04] V15 전에 있던 work_schedule 행은 마이그레이션 뒤 checkin_code가 숫자 6자리이고 checkin_fail_count가 0이다")
  void existingRowsGetCodes() {
    String url = recreateDatabase("farmlink_v15");
    Flyway before = flyway(url, "14");
    before.migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v15@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long memberId = jdbc.queryForObject("SELECT id FROM member", Long.class);
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address,"
            + " start_time, end_time, headcount, daily_wage, first_work_date, last_work_date,"
            + " status, created_at, updated_at) VALUES (?, '사과 수확', '47', 'APPLE', 'HARVEST',"
            + " '경북 안동시', '08:00', '17:00', 3, 120000, '2031-04-01', '2031-04-03', 'OPEN',"
            + " NOW(), NOW())",
        memberId);
    long jobId = jdbc.queryForObject("SELECT id FROM job_post", Long.class);
    jdbc.update(
        "INSERT INTO job_application (job_post_id, applicant_id, status, applied_at)"
            + " VALUES (?, ?, 'ACCEPTED', NOW())",
        jobId,
        memberId);
    long applicationId = jdbc.queryForObject("SELECT id FROM job_application", Long.class);
    for (int day = 1; day <= 3; day++) {
      jdbc.update(
          "INSERT INTO work_schedule (application_id, worker_id, work_date) VALUES (?, ?, ?)",
          applicationId,
          memberId,
          "2031-04-0" + day);
    }

    flyway(url, "15").migrate();

    List<String> codes = jdbc.queryForList("SELECT checkin_code FROM work_schedule", String.class);
    assertThat(codes).hasSize(3).allMatch(code -> code.matches("\\d{6}"));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE checkin_fail_count <> 0", Integer.class))
        .isZero();
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
