package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.grade.domain.GradeChangePeriod;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MapperQuery;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class BatchRowsReadTest extends IntegrationTestBase {

  private static final String DATABASE = "farmlink_rows_read";

  private static Connection connection;
  private static LocalDate today;

  @Autowired SqlSessionFactory sqlSessionFactory;

  @BeforeAll
  static void seedFiftyThousandMembers() throws SQLException {
    String url = recreateDatabase(DATABASE);
    Flyway.configure()
        .dataSource(url, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    connection = DriverManager.getConnection(url, dbUsername(), dbPassword());
    for (String script :
        List.of("job_post_10k", "member_50k", "grade_penalty", "hot_member", "batch_targets")) {
      ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/perf/" + script + ".sql"));
    }
    today = one("SELECT CURDATE()", LocalDate.class);
  }

  @AfterAll
  static void dropSeed() throws SQLException {
    if (connection == null) {
      return;
    }
    try (Connection seeded = connection;
        Statement statement = seeded.createStatement()) {
      statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
    }
  }

  @Test
  @DisplayName("회원 5만 명 시드에서 일 배치의 대상 조회는 대상을 찾고 읽는 행이 상한 이하다 (#610)")
  void batchTargetQueriesReadWithinLimits() throws SQLException {
    LocalDate target = today.minusDays(1);

    assertReadsWithin(
        15_000, "job.mapper.JobMapper.findCloseRecruitingTargets", Map.of("targetDate", target));
    assertReadsWithin(
        12_000, "job.mapper.JobMapper.findFinishedClosedIds", Map.of("targetDate", target));
    assertReadsWithin(
        80_000,
        "application.mapper.ApplicationMapper.findExpirableApplications",
        Map.of("appliedBefore", target.minusDays(2).atStartOfDay()));
    assertReadsWithin(
        10_000,
        "application.mapper.ApplicationMapper.findAutoAttendTargetIds",
        Map.of(
            "lastWorkDate",
            target.minusDays(3),
            "disputableCheckedFrom",
            target.minusDays(2).atStartOfDay()));
    assertReadsWithin(
        30_000,
        "application.mapper.ApplicationMapper.findAttendanceNoticeTargets",
        Map.of("lastWorkDate", target.minusDays(2)));
    assertReadsWithin(
        4_000,
        "application.mapper.ApplicationMapper.findWorkReminderTargets",
        Map.of("workDate", target.plusDays(2)));
  }

  @Test
  @DisplayName("[NOT-02] 회원 5만 명 시드에서 모집 마감 한 묶음의 공고 200건 제목 조회는 읽는 행이 상한 이하다 (#936)")
  void closeNoticeTitleQueryReadsWithinLimit() throws SQLException {
    assertReadsWithin(500, "job.mapper.JobMapper.findTitles", Map.of("ids", lastJobs(200)));
  }

  @Test
  @DisplayName("[GRD-02] 회원 5만 명 시드에서 등급 증분 대상 조회와 청크 하나인 회원 500명의 실적 집계는 읽는 행이 상한 이하다 (#610)")
  void gradeQueriesReadWithinLimits() throws SQLException {
    LocalDate target = today.minusDays(1);

    assertReadsWithin(
        20_000,
        "grade.mapper.GradeMapper.findChangedTargetIds",
        GradeChangePeriod.between(target.minusDays(1), target, 365, 90));
    assertReadsWithin(
        20_000,
        "grade.mapper.GradeMapper.findStatsByIds",
        Map.of(
            "memberIds",
            lastMembers(),
            "targetDate",
            target,
            "since",
            target.minusDays(364),
            "settledDays",
            7));
  }

  @Test
  @DisplayName("회원 5만 명 시드에서 평가가 몰린 회원의 통계, 구직 글 검색, 지원자 목록, 내 지원 목록은 읽는 행이 상한 이하다 (#610)")
  void memberPagesReadWithinLimits() throws SQLException {
    long hotPoster = one("SELECT id FROM member WHERE email LIKE 'perf-hot-poster%'", Long.class);
    long viewer = one("SELECT MIN(id) FROM member WHERE email LIKE 'perf-worker%'", Long.class);
    long finishedJob = one("SELECT MIN(id) FROM job_post WHERE title LIKE '지난 공고 %'", Long.class);
    Map<String, Object> page = new HashMap<>(Map.of("today", today, "limit", 20, "offset", 0));

    assertReadsWithin(
        6_000,
        "member.mapper.MemberMapper.findStats",
        Map.of("memberId", hotPoster, "id", hotPoster, "today", today));
    page.put("viewerId", viewer);
    assertReadsWithin(1_000, "seeker.mapper.SeekerPostMapper.search", page);
    page.put("jobId", finishedJob);
    page.put("orderBy", "a.applied_at DESC, a.id DESC");
    assertReadsWithin(500, "application.mapper.ApplicationMapper.findByJobRows", page);
    page.put(
        "workDate",
        one("SELECT first_work_date FROM job_post WHERE id = " + finishedJob, LocalDate.class));
    assertReadsWithin(500, "application.mapper.ApplicationMapper.findByJobRows", page);
    assertReadsWithin(500, "application.mapper.ApplicationMapper.countByJob", page);
    page.remove("workDate");
    page.put(
        "workerId", one("SELECT id FROM member WHERE email LIKE 'perf-hot-worker%'", Long.class));
    assertReadsWithin(1_000, "application.mapper.ApplicationMapper.findMineRows", page);
  }

  private void assertReadsWithin(long limit, String statement, Object params) throws SQLException {
    MapperQuery query = MapperQuery.of(sqlSessionFactory, "com.farmlink." + statement, params);

    assertThat(query.rows(connection)).as(statement).isNotEmpty();
    assertThat(query.rowsRead(connection))
        .as(() -> statement + " " + query.explain(connection))
        .isBetween(1L, limit);
  }

  private static List<Long> lastJobs(int count) throws SQLException {
    List<Long> ids = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery("SELECT id FROM job_post ORDER BY id DESC LIMIT " + count)) {
      while (rs.next()) {
        ids.add(rs.getLong(1));
      }
    }
    return ids;
  }

  private static List<Long> lastMembers() throws SQLException {
    List<Long> ids = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "SELECT id FROM member WHERE member_type = 'USER' ORDER BY id DESC LIMIT 500")) {
      while (rs.next()) {
        ids.add(rs.getLong(1));
      }
    }
    return ids;
  }

  private static <T> T one(String sql, Class<T> type) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet rs = statement.executeQuery(sql)) {
      rs.next();
      return rs.getObject(1, type);
    }
  }
}
