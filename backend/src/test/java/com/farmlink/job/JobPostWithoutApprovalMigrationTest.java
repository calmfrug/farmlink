package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JobPostWithoutApprovalMigrationTest extends IntegrationTestBase {

  private static final String OLD_REJECT_REASON = "사진이 부족합니다.";

  @Test
  @DisplayName(
      "[JOB-04] V19까지 적용한 DB에 V20을 적용하면 PENDING은 OPEN, REJECTED는 HIDDEN(옛 사유·updated_at·hidden_by NULL)이 되고 OPEN은 그대로이며 JOB_APPROVED·JOB_REJECTED 알림만 지워진다")
  void convertsRowsAndDeletesNotifications() {
    String url = recreateDatabase("farmlink_v20");
    flyway(url, "19").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v20@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long memberId = jdbc.queryForObject("SELECT id FROM member", Long.class);
    long pending = insertJob(jdbc, memberId, "PENDING", null);
    long rejected = insertJob(jdbc, memberId, "REJECTED", OLD_REJECT_REASON);
    long open = insertJob(jdbc, memberId, "OPEN", null);
    for (String type : List.of("JOB_APPROVED", "JOB_REJECTED", "JOB_CANCELED")) {
      jdbc.update(
          "INSERT INTO notification (member_id, type, message, job_post_id, created_at)"
              + " VALUES (?, ?, '문구', ?, NOW())",
          memberId,
          type,
          open);
    }

    flyway(url, "20").migrate();

    assertThat(statusOf(jdbc, pending)).isEqualTo("OPEN");
    assertThat(statusOf(jdbc, open)).isEqualTo("OPEN");
    Map<String, Object> hidden =
        jdbc.queryForMap(
            "SELECT status, hidden_reason, hidden_by, hidden_at, updated_at FROM job_post"
                + " WHERE id = ?",
            rejected);
    assertThat(hidden)
        .containsEntry("status", "HIDDEN")
        .containsEntry("hidden_reason", OLD_REJECT_REASON)
        .containsEntry("hidden_by", null);
    assertThat(hidden.get("hidden_at")).isEqualTo(hidden.get("updated_at"));
    assertThat(jdbc.queryForList("SELECT type FROM notification", String.class))
        .containsExactly("JOB_CANCELED");
  }

  @Test
  @DisplayName("[JOB-04] V20 적용 뒤 status를 비우고 넣은 job_post 행의 status는 OPEN이다")
  void statusDefaultsToOpen() {
    String url = recreateDatabase("farmlink_v20_default");
    flyway(url, "20").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES ('v20d@farm.com', 'x', '김농부', '010-1234-5678',"
            + " 'USER', 'ACTIVE', 'SPROUT', NOW(), NOW())");
    long memberId = jdbc.queryForObject("SELECT id FROM member", Long.class);

    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address,"
            + " start_time, end_time, headcount, daily_wage, first_work_date, last_work_date,"
            + " created_at, updated_at) VALUES (?, '사과 수확', '47', 'APPLE', 'HARVEST',"
            + " '경북 안동시', '08:00', '17:00', 3, 120000, '2031-04-01', '2031-04-03', NOW(),"
            + " NOW())",
        memberId);

    assertThat(jdbc.queryForObject("SELECT status FROM job_post", String.class)).isEqualTo("OPEN");
  }

  private static long insertJob(JdbcTemplate jdbc, long memberId, String status, String reason) {
    jdbc.update(
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address,"
            + " start_time, end_time, headcount, daily_wage, first_work_date, last_work_date,"
            + " status, reject_reason, created_at, updated_at) VALUES (?, '사과 수확', '47',"
            + " 'APPLE', 'HARVEST', '경북 안동시', '08:00', '17:00', 3, 120000, '2031-04-01',"
            + " '2031-04-03', ?, ?, '2031-03-01 09:00:00', '2031-03-02 10:00:00')",
        memberId,
        status,
        reason);
    return jdbc.queryForObject("SELECT MAX(id) FROM job_post", Long.class);
  }

  private static String statusOf(JdbcTemplate jdbc, long id) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, id);
  }

  private static Flyway flyway(String url, String target) {
    return Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }
}
