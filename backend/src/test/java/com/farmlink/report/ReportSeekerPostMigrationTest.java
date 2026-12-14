package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ReportSeekerPostMigrationTest extends IntegrationTestBase {

  @Test
  @DisplayName(
      "[RPT-01] V20까지 적용한 DB에 신고 행과 REPORT_REASON 코드가 있을 때 V21을 적용하면 기존 신고의 seeker_post_id는 NULL이고 정렬은 NO_SHOW, UNPAID, ABUSE, FAKE_POST, BAD_POST, ETC 순이며 FAKE_POST는 남는다")
  void addsSeekerPostColumnAndBadPostCode() {
    String url = recreateDatabase("farmlink_v21");
    flyway(url, "20").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    long reporterId = insertMember(jdbc, "r21@farm.com");
    long targetId = insertMember(jdbc, "t21@farm.com");
    jdbc.update(
        "INSERT INTO report (reporter_id, target_id, reason_type, content, created_at)"
            + " VALUES (?, ?, 'FAKE_POST', '허위 공고라서 신고합니다.', NOW())",
        reporterId,
        targetId);

    flyway(url, "21").migrate();

    assertThat(jdbc.queryForObject("SELECT seeker_post_id FROM report", Long.class)).isNull();
    assertThat(
            jdbc.queryForList(
                "SELECT CONCAT(code, ':', sort_order) FROM common_code"
                    + " WHERE group_code = 'REPORT_REASON' ORDER BY sort_order",
                String.class))
        .containsExactly("NO_SHOW:1", "UNPAID:2", "ABUSE:3", "FAKE_POST:4", "BAD_POST:5", "ETC:6");
    assertThat(
            jdbc.queryForObject(
                "SELECT code_name FROM common_code WHERE code = 'BAD_POST'", String.class))
        .isEqualTo("부적절한 글");
  }

  @Test
  @DisplayName("[RPT-01] V21 적용 뒤 없는 구직 글 id로 신고를 INSERT하면 FK 오류다")
  void seekerPostForeignKey() {
    String url = recreateDatabase("farmlink_v21_fk");
    flyway(url, "21").migrate();
    JdbcTemplate jdbc =
        new JdbcTemplate(new DriverManagerDataSource(url, dbUsername(), dbPassword()));
    long reporterId = insertMember(jdbc, "r21fk@farm.com");
    long targetId = insertMember(jdbc, "t21fk@farm.com");

    assertThatThrownBy(() ->
            jdbc.update(
                "INSERT INTO report (reporter_id, target_id, seeker_post_id, reason_type,"
                    + " content, created_at) VALUES (?, ?, 999999, 'BAD_POST',"
                    + " '부적절한 글이라 신고합니다.', NOW())",
                reporterId,
                targetId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private static long insertMember(JdbcTemplate jdbc, String email) {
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
