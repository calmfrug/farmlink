package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GradeStatsExplainTest extends IntegrationTestBase {

  private static final JsonMapper JSON = JsonMapper.shared();
  private static final int SMALL_DISPUTES = 80;
  private static final int MAX_ROWS_PER_MEMBER = 2;

  @Autowired SqlSessionFactory sqlSessionFactory;

  private String perfUrl;
  private LocalDate today;
  private long target;
  private long admin;
  private long lower;
  private long higher;
  private final List<Long> others = new ArrayList<>();
  private final List<Long> batchMembers = new ArrayList<>();
  private int nextDispute;

  @BeforeEach
  void seed() throws SQLException {
    perfUrl = recreateDatabase("farmlink_grade_explain");
    Flyway.configure()
        .dataSource(perfUrl, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    try (Connection c = connect()) {
      try (ResultSet rs = c.createStatement().executeQuery("SELECT CURDATE()")) {
        rs.next();
        today = rs.getObject(1, LocalDate.class);
      }
      lower = insertMember(c, "lower@explain.local", "USER");
      target = insertMember(c, "target@explain.local", "USER");
      higher = insertMember(c, "higher@explain.local", "USER");
      admin = insertMember(c, "admin@explain.local", "ADMIN");
      batchMembers.addAll(List.of(lower, target, higher));
      for (int i = 0; i < 97; i++) {
        long member = insertMember(c, "other" + i + "@explain.local", "USER");
        others.add(member);
        batchMembers.add(member);
      }

      long targetJob = insertJob(c, target, "CLOSED");
      long lowerJob = insertJob(c, lower, "CLOSED");
      long targetApplication = insertApplication(c, targetJob, others.get(0), "CANCELED", "POSTER");
      setCanceled(c, targetApplication);
      long completedApplication = insertApplication(c, lowerJob, target, "COMPLETED", null);
      finish(c, completedApplication, today.minusDays(1).atTime(18, 0));
      insertWorkSchedule(
          c,
          completedApplication,
          target,
          today.minusDays(1),
          "NO_SHOW",
          "POSTER",
          today.minusDays(1).atTime(18, 0));

      long targetDisputeWorkerApp = insertApplication(c, lowerJob, target, "NO_SHOW", null);
      insertDispute(
          c, targetDisputeWorkerApp, target, others.get(1), "DISMISSED", today.minusDays(100));
      long targetDisputePosterApp =
          insertApplication(c, targetJob, others.get(2), "COMPLETED", null);
      insertDispute(
          c, targetDisputePosterApp, others.get(2), target, "ACCEPTED", today.minusDays(2));

      insertBlock(c, lower, target);
      insertBlock(c, target, higher);

      insertOthersDisputes(c, SMALL_DISPUTES);
      analyze(c);
    }
  }

  @Test
  @DisplayName("[GRD-02] 회원 한 명 조회는 분쟁 두 인덱스, 지각 취소 커버링 인덱스, 차단 인덱스를 쓰고 읽는 행이 상한 이하다")
  void singleMemberUsesDedicatedIndexesWithinRowLimit() throws Exception {
    JsonNode stats = explainStats(List.of(target));

    assertDedicatedStatsIndexes(stats);
    assertThat(maxRowsExamined(stats))
        .as(stats.toPrettyString())
        .isLessThanOrEqualTo(MAX_ROWS_PER_MEMBER);

    JsonNode activity = explainActivity();
    assertBlockIndexes(activity);
    assertThat(maxRowsExamined(activity))
        .as(activity.toPrettyString())
        .isLessThanOrEqualTo(MAX_ROWS_PER_MEMBER);
  }

  @Test
  @DisplayName("[GRD-02] 다른 회원의 분쟁을 10배로 늘려도 회원 한 명 조회의 인덱스와 회원당 읽는 행 상한이 그대로다")
  void otherMembersDisputesDoNotChangePerMemberPlan() throws Exception {
    JsonNode smallStats = explainStats(List.of(target));
    JsonNode smallActivity = explainActivity();
    assertDedicatedStatsIndexes(smallStats);
    assertThat(maxRowsExamined(smallStats))
        .as(smallStats.toPrettyString())
        .isLessThanOrEqualTo(MAX_ROWS_PER_MEMBER);
    assertBlockIndexes(smallActivity);
    assertThat(maxRowsExamined(smallActivity))
        .as(smallActivity.toPrettyString())
        .isLessThanOrEqualTo(MAX_ROWS_PER_MEMBER);

    try (Connection c = connect()) {
      insertOthersDisputes(c, SMALL_DISPUTES * 9);
      analyze(c);
    }

    JsonNode largeStats = explainStats(List.of(target));
    JsonNode largeActivity = explainActivity();
    assertDedicatedStatsIndexes(largeStats);
    assertThat(maxRowsExamined(largeStats))
        .as(largeStats.toPrettyString())
        .isLessThanOrEqualTo(MAX_ROWS_PER_MEMBER);
    assertBlockIndexes(largeActivity);
    assertThat(maxRowsExamined(largeActivity))
        .as(largeActivity.toPrettyString())
        .isLessThanOrEqualTo(MAX_ROWS_PER_MEMBER);
  }

  @Test
  @DisplayName("[GRD-02] 회원 100명을 한 번에 읽는 실적 집계도 분쟁 두 인덱스와 지각 취소 인덱스를 쓴다")
  void batchOfHundredMembersUsesDedicatedIndexes() throws Exception {
    JsonNode stats = explainStats(batchMembers);

    assertThat(keys(stats))
        .as(stats.toPrettyString())
        .contains(
            "idx_attendance_dispute_worker_status_processed",
            "idx_attendance_dispute_poster_status_processed",
            "idx_job_application_post_status_cancel");
    List<JsonNode> disputes =
        tables(stats).stream()
            .filter(table -> table.path("key").asText("").startsWith("idx_attendance_dispute_"))
            .toList();
    assertThat(disputes)
        .as(stats.toPrettyString())
        .hasSize(2)
        .allSatisfy(table -> {
          assertThat(table.path("access_type").asText()).isEqualTo("ref");
          assertThat(table.path("used_key_parts").size()).isGreaterThanOrEqualTo(2);
        });
  }

  private void assertDedicatedStatsIndexes(JsonNode stats) {
    assertThat(keys(stats))
        .as(stats.toPrettyString())
        .contains(
            "idx_attendance_dispute_worker_status_processed",
            "idx_attendance_dispute_poster_status_processed",
            "idx_job_application_post_status_cancel");
    assertThat(tables(stats))
        .as(stats.toPrettyString())
        .anySatisfy(table -> {
          assertThat(table.path("key").asText())
              .isEqualTo("idx_job_application_post_status_cancel");
          assertThat(table.path("using_index").asBoolean()).isTrue();
        });
  }

  private void assertBlockIndexes(JsonNode activity) throws SQLException {
    List<JsonNode> blocks =
        tables(activity).stream()
            .filter(table -> "mb".equals(table.path("table_name").asText()))
            .toList();
    assertThat(blocks).as(activity.toPrettyString()).hasSize(2);
    List<String> firstColumns = new ArrayList<>();
    try (Connection c = connect();
        PreparedStatement ps =
            c.prepareStatement(
                "SELECT COLUMN_NAME FROM information_schema.STATISTICS"
                    + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'member_block'"
                    + " AND INDEX_NAME = ? AND SEQ_IN_INDEX = 1")) {
      for (JsonNode block : blocks) {
        String key = block.path("key").asText(null);
        assertThat(key).as(activity.toPrettyString()).isNotNull();
        ps.setString(1, key);
        try (ResultSet rs = ps.executeQuery()) {
          assertThat(rs.next()).as(activity.toPrettyString()).isTrue();
          firstColumns.add(rs.getString(1));
        }
      }
    }
    assertThat(firstColumns)
        .as(activity.toPrettyString())
        .containsExactlyInAnyOrder("member_low_id", "member_high_id");
  }

  private JsonNode explainStats(List<Long> memberIds) throws Exception {
    Map<String, Object> params = new HashMap<>();
    params.put("memberIds", memberIds);
    params.put("targetDate", today);
    params.put("since", today.minusDays(364));
    params.put("settledDays", 7);
    return explain("com.farmlink.grade.mapper.GradeMapper.findStatsByIds", params);
  }

  private JsonNode explainActivity() throws Exception {
    Map<String, Object> params = new HashMap<>();
    params.put("memberId", target);
    params.put("today", today);
    return explain("com.farmlink.member.mapper.MemberMapper.findActivity", params);
  }

  private JsonNode explain(String statement, Map<String, Object> params) throws Exception {
    BoundSql bound = boundSql(statement, params);
    String sql = "EXPLAIN FORMAT=JSON " + bound.getSql();
    try (Connection c = connect();
        PreparedStatement ps = c.prepareStatement(sql)) {
      bindValues(ps, parameterValues(bound, params));
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return JSON.readTree(rs.getString(1));
      }
    }
  }

  private BoundSql boundSql(String statement, Map<String, Object> params) {
    return sqlSessionFactory.getConfiguration().getMappedStatement(statement).getBoundSql(params);
  }

  private List<Object> parameterValues(BoundSql bound, Map<String, Object> params) {
    List<Object> values = new ArrayList<>();
    for (ParameterMapping mapping : bound.getParameterMappings()) {
      String property = mapping.getProperty();
      values.add(
          bound.hasAdditionalParameter(property)
              ? bound.getAdditionalParameter(property)
              : sqlSessionFactory.getConfiguration().newMetaObject(params).getValue(property));
    }
    return values;
  }

  private static void bindValues(PreparedStatement ps, List<Object> values) throws SQLException {
    for (int i = 0; i < values.size(); i++) {
      ps.setObject(i + 1, values.get(i));
    }
  }

  private static List<JsonNode> tables(JsonNode root) {
    List<JsonNode> tables = new ArrayList<>();
    collect(root, tables);
    return tables;
  }

  private static void collect(JsonNode node, List<JsonNode> tables) {
    if (node.isObject()) {
      if (node.has("table_name")) {
        tables.add(node);
      }
      node.properties().forEach(entry -> collect(entry.getValue(), tables));
    } else if (node.isArray()) {
      node.forEach(child -> collect(child, tables));
    }
  }

  private static List<String> keys(JsonNode root) {
    return tables(root).stream()
        .map(table -> table.path("key").asText(null))
        .filter(key -> key != null)
        .distinct()
        .toList();
  }

  private static int maxRowsExamined(JsonNode root) {
    return tables(root).stream()
        .mapToInt(table -> table.path("rows_examined_per_scan").asInt(0))
        .max()
        .orElse(0);
  }

  private void insertOthersDisputes(Connection c, int count) throws SQLException {
    for (int i = 0; i < count; i++) {
      int k = nextDispute++;
      long worker = others.get(k % others.size());
      long poster = others.get((k + 1) % others.size());
      long job = insertJob(c, poster, "CLOSED");
      String status = k % 2 == 0 ? "DISMISSED" : "ACCEPTED";
      long application =
          insertApplication(
              c, job, worker, "ACCEPTED".equals(status) ? "COMPLETED" : "NO_SHOW", null);
      insertDispute(c, application, worker, poster, status, today.minusDays(400 + k));
      setCanceled(
          c, insertApplication(c, job, others.get((k + 2) % others.size()), "CANCELED", "POSTER"));
    }
  }

  private long insertMember(Connection c, String email, String type) throws SQLException {
    String sql =
        "INSERT INTO member (email, password, name, member_type, status, grade_code, created_at,"
            + " updated_at) VALUES (?, 'hash', '설명회원', ?, 'ACTIVE', ?, NOW(), NOW())";
    try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      ps.setString(1, email);
      ps.setString(2, type);
      ps.setString(3, "USER".equals(type) ? "SPROUT" : null);
      ps.executeUpdate();
      return generatedKey(ps);
    }
  }

  private long insertJob(Connection c, long posterId, String status) throws SQLException {
    LocalDate first = today.minusDays(5);
    String sql =
        "INSERT INTO job_post (poster_id, title, region_code, crop_code, work_type_code, address,"
            + " start_time, headcount, daily_wage, first_work_date, last_work_date, status,"
            + " created_at, updated_at) VALUES (?, '설명 공고', '47', 'FRUIT', 'HARVEST',"
            + " '경북 안동시', '08:00:00', 3, 120000, ?, ?, ?, NOW(), NOW())";
    try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      ps.setLong(1, posterId);
      ps.setObject(2, first);
      ps.setObject(3, first.plusDays(1));
      ps.setString(4, status);
      ps.executeUpdate();
      return generatedKey(ps);
    }
  }

  private long insertApplication(
      Connection c, long jobId, long applicantId, String status, String canceledBy)
      throws SQLException {
    String sql =
        "INSERT INTO job_application (job_post_id, applicant_id, status, canceled_by, applied_at,"
            + " accepted_at) VALUES (?, ?, ?, ?, ?, ?)";
    try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      ps.setLong(1, jobId);
      ps.setLong(2, applicantId);
      ps.setString(3, status);
      ps.setString(4, canceledBy);
      ps.setObject(5, today.minusDays(6).atTime(9, 0));
      ps.setObject(
          6,
          List.of("ACCEPTED", "COMPLETED", "NO_SHOW", "CANCELED").contains(status)
              ? today.minusDays(5).atTime(9, 10)
              : null);
      ps.executeUpdate();
      return generatedKey(ps);
    }
  }

  private void setCanceled(Connection c, long applicationId) throws SQLException {
    try (PreparedStatement ps =
        c.prepareStatement(
            "UPDATE job_application SET canceled_at = ?, cancel_reason = '사정이 생겼습니다.'"
                + " WHERE id = ?")) {
      ps.setObject(1, today.minusDays(1).atTime(10, 0));
      ps.setLong(2, applicationId);
      ps.executeUpdate();
    }
  }

  private void finish(Connection c, long applicationId, LocalDateTime finishedAt)
      throws SQLException {
    try (PreparedStatement ps =
        c.prepareStatement("UPDATE job_application SET finished_at = ? WHERE id = ?")) {
      ps.setObject(1, finishedAt);
      ps.setLong(2, applicationId);
      ps.executeUpdate();
    }
  }

  private long insertWorkSchedule(
      Connection c,
      long applicationId,
      long workerId,
      LocalDate workDate,
      String attendance,
      String checkedBy,
      LocalDateTime checkedAt)
      throws SQLException {
    String sql =
        "INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checked_at,"
            + " checked_by, checkin_code) VALUES (?, ?, ?, ?, ?, ?, '123456')";
    try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
      ps.setLong(1, applicationId);
      ps.setLong(2, workerId);
      ps.setObject(3, workDate);
      ps.setString(4, attendance);
      ps.setObject(5, checkedAt);
      ps.setString(6, checkedBy);
      ps.executeUpdate();
      return generatedKey(ps);
    }
  }

  private void insertDispute(
      Connection c,
      long applicationId,
      long workerId,
      long posterId,
      String status,
      LocalDate workDate)
      throws SQLException {
    LocalDateTime processedAt = today.minusDays(1).atTime(12, 0);
    long scheduleId =
        insertWorkSchedule(
            c,
            applicationId,
            workerId,
            workDate,
            "ACCEPTED".equals(status) ? "ATTENDED" : "NO_SHOW",
            "ADMIN",
            processedAt);
    try (PreparedStatement ps =
        c.prepareStatement(
            "INSERT INTO attendance_dispute (schedule_id, application_id, worker_id, poster_id,"
                + " reason, no_show_at, status, admin_id, admin_comment, created_at,"
                + " processed_at) VALUES (?, ?, ?, ?, '출근했습니다.', ?, ?, ?, '판정했습니다.', ?,"
                + " ?)")) {
      ps.setLong(1, scheduleId);
      ps.setLong(2, applicationId);
      ps.setLong(3, workerId);
      ps.setLong(4, posterId);
      ps.setObject(5, today.minusDays(3).atTime(18, 0));
      ps.setString(6, status);
      ps.setLong(7, admin);
      ps.setObject(8, processedAt.minusHours(1));
      ps.setObject(9, processedAt);
      ps.executeUpdate();
    }
  }

  private void insertBlock(Connection c, long a, long b) throws SQLException {
    try (PreparedStatement ps =
        c.prepareStatement(
            "INSERT INTO member_block (member_low_id, member_high_id, reason, blocked_by,"
                + " created_at) VALUES (?, ?, '설명 차단', ?, NOW())")) {
      ps.setLong(1, Math.min(a, b));
      ps.setLong(2, Math.max(a, b));
      ps.setLong(3, admin);
      ps.executeUpdate();
    }
  }

  private static long generatedKey(PreparedStatement ps) throws SQLException {
    try (ResultSet rs = ps.getGeneratedKeys()) {
      rs.next();
      return rs.getLong(1);
    }
  }

  private static void analyze(Connection c) throws SQLException {
    try (Statement s = c.createStatement()) {
      s.execute(
          "ANALYZE TABLE member, job_post, job_application, work_schedule, attendance_dispute,"
              + " review, member_block");
    }
  }

  private Connection connect() throws SQLException {
    return DriverManager.getConnection(perfUrl, dbUsername(), dbPassword());
  }
}
