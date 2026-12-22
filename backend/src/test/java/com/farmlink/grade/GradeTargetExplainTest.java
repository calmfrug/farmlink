package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.grade.domain.GradeChangePeriod;
import com.farmlink.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GradeTargetExplainTest extends IntegrationTestBase {

  private static final int ROWS = 4_000;
  private static final String AT = "TIMESTAMP(CURDATE()) - INTERVAL (n % 400) DAY";

  @Autowired SqlSessionFactory sqlSessionFactory;

  private String url;

  @Test
  @DisplayName("[GRD-02] 등급 증분 대상 조회는 실적 테이블을 모두 날짜 범위 인덱스로 읽고 전체를 훑지 않는다")
  void changedTargetsReadOnlyDateRanges() throws Exception {
    seed();

    JsonNode plan = explain();

    assertThat(accesses(plan))
        .as(plan.toPrettyString())
        .containsExactlyInAnyOrder(
            "rv range idx_review_created_reviewee",
            "rv range idx_review_created_reviewee",
            "ja range idx_job_application_status_finished",
            "ja range idx_job_application_status_finished",
            "jp range idx_job_post_status_completed_at",
            "jp range idx_job_post_status_completed_at",
            "ws range idx_work_schedule_attendance_date",
            "ja range idx_job_application_canceled_by_at",
            "jp eq_ref PRIMARY",
            "ad range idx_attendance_dispute_status_created",
            "ad range idx_attendance_dispute_processed",
            "ad range idx_attendance_dispute_processed",
            "lm range idx_member_grade_locked_until",
            "m eq_ref PRIMARY");
  }

  private void seed() throws SQLException {
    url = recreateDatabase("farmlink_grade_target_explain");
    Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    try (Connection c = connect();
        Statement s = c.createStatement()) {
      s.execute("SET SESSION cte_max_recursion_depth = 100000");
      s.execute("CREATE TABLE seq (n INT PRIMARY KEY)");
      s.execute(
          "INSERT INTO seq WITH RECURSIVE r AS (SELECT 1 AS n UNION ALL SELECT n + 1 FROM r"
              + " WHERE n < "
              + ROWS
              + ") SELECT n FROM r");
      s.execute(
          "INSERT INTO member (id, email, password, name, member_type, status, grade_code,"
              + " grade_locked_until, created_at, updated_at) SELECT n, CONCAT('t', n, '@explain.local'),"
              + " 'hash', '설명회원', 'USER', 'ACTIVE', 'SPROUT',"
              + " IF(n % 10 = 0, CURDATE() + INTERVAL (n % 300) - 100 DAY, NULL), NOW(), NOW() FROM seq");
      s.execute(
          "INSERT INTO job_post (id, poster_id, title, region_code, crop_code, work_type_code,"
              + " address, start_time, headcount, daily_wage, first_work_date, last_work_date,"
              + " status, completed_at, created_at, updated_at) SELECT n, n, '설명 공고', '47',"
              + " 'FRUIT', 'HARVEST', '경북 안동시', '08:00:00', 3, 120000, DATE("
              + AT
              + "), DATE("
              + AT
              + "), 'COMPLETED', "
              + AT
              + ", "
              + AT
              + ", "
              + AT
              + " FROM seq");
      s.execute(
          "INSERT INTO job_application (id, job_post_id, applicant_id, status, applied_at,"
              + " accepted_at, canceled_by, canceled_at, finished_at) SELECT n, n, "
              + ROWS
              + " + 1 - n, IF(n % 5 = 0, 'CANCELED', 'COMPLETED'), "
              + AT
              + ", "
              + AT
              + ", IF(n % 5 = 0, IF(n % 10 = 0, 'POSTER', 'WORKER'), NULL), IF(n % 5 = 0, "
              + AT
              + ", NULL), IF(n % 5 = 0, NULL, "
              + AT
              + ") FROM seq");
      s.execute(
          "INSERT INTO review (application_id, reviewer_id, reviewee_id, rating, created_at)"
              + " SELECT n, n, "
              + ROWS
              + " + 1 - n, 5, "
              + AT
              + " FROM seq");
      s.execute(
          "INSERT INTO work_schedule (id, application_id, worker_id, work_date, attendance,"
              + " checked_at, checked_by, checkin_code) SELECT n, n, "
              + ROWS
              + " + 1 - n, DATE("
              + AT
              + "), IF(n % 10 = 1, 'NO_SHOW', 'ATTENDED'), "
              + AT
              + ", 'POSTER', '123456' FROM seq");
      s.execute(
          "INSERT INTO attendance_dispute (schedule_id, application_id, worker_id, poster_id,"
              + " reason, no_show_at, status, created_at, processed_at) SELECT n, n, "
              + ROWS
              + " + 1 - n, n, '출근했습니다.', "
              + AT
              + ", IF(n % 2 = 0, 'DISMISSED', 'ACCEPTED'), "
              + AT
              + ", "
              + AT
              + " FROM seq");
      s.execute(
          "ANALYZE TABLE member, job_post, job_application, review, work_schedule,"
              + " attendance_dispute");
    }
  }

  private JsonNode explain() throws Exception {
    LocalDate targetDate = LocalDate.now().minusDays(1);
    GradeChangePeriod period =
        GradeChangePeriod.between(targetDate.minusDays(1), targetDate, 365, 90);
    BoundSql bound =
        sqlSessionFactory
            .getConfiguration()
            .getMappedStatement("com.farmlink.grade.mapper.GradeMapper.findChangedTargetIds")
            .getBoundSql(period);
    MetaObject values = sqlSessionFactory.getConfiguration().newMetaObject(period);
    try (Connection c = connect();
        PreparedStatement ps = c.prepareStatement("EXPLAIN FORMAT=JSON " + bound.getSql())) {
      int index = 1;
      for (ParameterMapping mapping : bound.getParameterMappings()) {
        ps.setObject(index++, values.getValue(mapping.getProperty()));
      }
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return JsonMapper.shared().readTree(rs.getString(1));
      }
    }
  }

  private static List<String> accesses(JsonNode plan) {
    List<String> accesses = new ArrayList<>();
    collect(plan, accesses);
    return accesses;
  }

  private static void collect(JsonNode node, List<String> accesses) {
    if (node.has("table_name") && node.has("key")) {
      accesses.add(
          node.path("table_name").asText()
              + " "
              + node.path("access_type").asText()
              + " "
              + node.path("key").asText());
    } else if (node.has("table_name")
        && !node.path("table_name").asText().startsWith("<union")
        && !"changed".equals(node.path("table_name").asText())) {
      accesses.add(node.path("table_name").asText() + " " + node.path("access_type").asText());
    }
    node.forEach(child -> collect(child, accesses));
  }

  private Connection connect() throws SQLException {
    return DriverManager.getConnection(url, dbUsername(), dbPassword());
  }
}
