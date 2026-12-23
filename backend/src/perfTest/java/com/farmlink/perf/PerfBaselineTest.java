package com.farmlink.perf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.farmlink.application.domain.ApplicantSort;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.common.dto.CountedCursorPage;
import com.farmlink.job.domain.JobCursor;
import com.farmlink.job.domain.JobSort;
import com.farmlink.job.dto.JobSearchLocation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(
    properties = {
      "ADMIN_EMAIL=",
      "ADMIN_PASSWORD=",
      "spring.datasource.url=${PERF_JDBC_URL:}",
      "spring.datasource.username=root",
      "spring.datasource.password=root",
      "farmlink.upload-dir=build/perf-uploads"
    })
class PerfBaselineTest {

  private static final int TIMING_RUNS = 7;
  private static final Duration BATCH_WAIT = Duration.ofMinutes(60);
  private static final String HANDLER_SUM =
      "SELECT COALESCE(SUM(variable_value), 0) FROM performance_schema.session_status"
          + " WHERE variable_name LIKE 'Handler_read%'";
  private static final String BUFFER_POOL =
      "SELECT variable_value FROM performance_schema.global_status"
          + " WHERE variable_name = 'Innodb_buffer_pool_read_requests'";

  private static final long EMPTY_POOL_BYTES = 8L << 20;
  private static final String DISK_PAGES =
      "SELECT SUM(variable_value) FROM performance_schema.global_status WHERE variable_name IN"
          + " ('Innodb_buffer_pool_reads', 'Innodb_buffer_pool_read_ahead')";
  private static final String RESIZE_STATUS =
      "SELECT variable_value FROM performance_schema.global_status"
          + " WHERE variable_name = 'Innodb_buffer_pool_resize_status'";

  @Autowired DataSource dataSource;
  @Autowired SqlSessionFactory sqlSessionFactory;
  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;

  private final StringBuilder out = new StringBuilder();

  @Test
  @DisplayName("성능 기준값: 넓은 시드를 넣고 목록·후보 쿼리를 재고 일일 배치를 한 번 돌린다")
  void measureBaseline() throws Exception {
    try (Connection connection = dataSource.getConnection()) {
      PerfData.seed(connection, PerfData.DEFAULT_POSTS, PerfData.DEFAULT_DISPUTES);
      assertThat(
              scalar(
                  connection,
                  "SELECT COUNT(*) FROM job_application"
                      + " WHERE status IN ('COMPLETED', 'NO_SHOW') AND finished_at IS NULL",
                  Long.class))
          .as("끝난 지원인데 finished_at이 없는 시드 행")
          .isZero();
      assertThat(
              scalar(
                  connection,
                  "SELECT COUNT(*) FROM job_post_date d WHERE d.accepted_count <>"
                      + " (SELECT COUNT(*) FROM job_application a WHERE a.job_post_id = d.job_post_id"
                      + " AND a.status IN ('ACCEPTED', 'COMPLETED', 'NO_SHOW'))",
                  Long.class))
          .as("수락 인원이 ACCEPTED·COMPLETED·NO_SHOW 지원 수와 다른 시드 날짜")
          .isZero();
      LocalDate today = scalar(connection, "SELECT CURDATE()", LocalDate.class);
      LocalDate target = today.minusDays(1);
      Map<String, Object> pick = picks(connection);
      describe(connection, today, target, pick);
      measureQueries(connection, today, target, pick);
      runBatch(connection, target);
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-baseline"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("results.txt"), out.toString());
  }

  private Map<String, Object> picks(Connection c) throws SQLException {
    Map<String, Object> pick = new HashMap<>();
    pick.put(
        "jobId",
        scalar(
            c,
            "SELECT job_post_id FROM job_application GROUP BY job_post_id"
                + " ORDER BY COUNT(*) DESC, job_post_id LIMIT 1",
            Long.class));
    pick.put(
        "workerId",
        scalar(
            c,
            "SELECT worker_id FROM job_offer GROUP BY worker_id"
                + " ORDER BY COUNT(*) DESC, worker_id LIMIT 1",
            Long.class));
    pick.put(
        "viewerId",
        scalar(c, "SELECT MIN(id) FROM member WHERE email LIKE 'perf-worker%'", Long.class));
    pick.put(
        "regionCodes",
        rows(c, "SELECT code FROM common_code WHERE group_code = 'REGION' ORDER BY code").stream()
            .map(row -> (String) row.get("code"))
            .toList());
    return pick;
  }

  private void describe(Connection c, LocalDate today, LocalDate target, Map<String, Object> pick)
      throws SQLException {
    out.append("## env\n");
    out.append("mysql ").append(scalar(c, "SELECT VERSION()", String.class)).append('\n');
    out.append("innodb_buffer_pool_size ")
        .append(scalar(c, "SELECT @@innodb_buffer_pool_size", Long.class))
        .append('\n');
    out.append("today ").append(today).append(" target ").append(target).append('\n');
    out.append("picks ").append(pick).append('\n');
    for (String table :
        List.of(
            "member",
            "job_post",
            "job_application",
            "work_schedule",
            "settlement",
            "review",
            "notification",
            "seeker_post",
            "job_offer")) {
      out.append("rows ")
          .append(table)
          .append(' ')
          .append(scalar(c, "SELECT COUNT(*) FROM " + table, Long.class))
          .append('\n');
    }
  }

  private void measureQueries(
      Connection c, LocalDate today, LocalDate target, Map<String, Object> pick)
      throws SQLException {
    long jobId = (Long) pick.get("jobId");
    long workerId = (Long) pick.get("workerId");
    long viewerId = (Long) pick.get("viewerId");
    Map<String, Object> radius = Map.of("location", location());
    String latest = "j.created_at DESC, j.id DESC";

    query(
        c, "list/job search default", "JobMapper.search", jobList(null, null, null, latest, today));
    query(c, "list/job count default", "JobMapper.countSearch", jobFilter(null, null, null));
    query(
        c,
        "list/job count default viewer",
        "JobMapper.countSearch",
        withViewer(jobFilter(null, null, null), viewerId));
    query(
        c,
        "list/job search region+period",
        "JobMapper.search",
        jobList("47", today, today.plusDays(14), latest, today));
    query(
        c,
        "list/job count region+period",
        "JobMapper.countSearch",
        jobFilter("47", today, today.plusDays(14)));
    query(c, "list/seeker search", "SeekerPostMapper.search", seekerParams(viewerId, today));
    Map<String, Object> seekerKeyword = seekerParams(viewerId, today);
    seekerKeyword.put("keyword", "성능");
    seekerKeyword.put("searchType", "title");
    query(c, "list/seeker search keyword title", "SeekerPostMapper.search", seekerKeyword);
    for (ApplicantSort sort : ApplicantSort.values()) {
      Map<String, Object> params = new HashMap<>();
      params.put("jobId", jobId);
      params.put("today", today);
      params.put("orderBy", sort.orderBy());
      params.put("limit", 20);
      params.put("offset", 0L);
      query(c, "list/applicants " + sort.name(), "ApplicationMapper.findByJobRows", params);
    }
    query(
        c,
        "list/applicants count",
        "ApplicationMapper.countByJob",
        new HashMap<>(Map.of("jobId", jobId)));
    Map<String, Object> received = new HashMap<>();
    received.put("workerId", workerId);
    received.put("today", today);
    received.put("limit", 20);
    received.put("offset", 0L);
    query(c, "list/received offers", "JobOfferMapper.findReceivedRows", received);
    query(
        c,
        "list/received offers count",
        "JobOfferMapper.countReceived",
        new HashMap<>(Map.of("workerId", workerId)));

    query(
        c,
        "E/attendance notice targets",
        "ApplicationMapper.findAttendanceNoticeTargets",
        new HashMap<>(Map.of("lastWorkDate", target.minusDays(2))));
    Map<String, Object> stats = new HashMap<>();
    stats.put("statDate", target);
    stats.put("regionCodes", pick.get("regionCodes"));
    query(c, "E/daily stats upsert", "StatsMapper.upsertDaily", stats);
    query(
        c,
        "E/work reminder targets",
        "ApplicationMapper.findWorkReminderTargets",
        new HashMap<>(Map.of("workDate", target.plusDays(2))));

    Map<String, Object> radiusList = jobList(null, null, null, latest, today);
    radiusList.putAll(radius);
    Map<String, Object> radiusCount = jobFilter(null, null, null);
    radiusCount.putAll(radius);
    query(c, "F/radius list", "JobMapper.search", radiusList);
    query(c, "F/radius count", "JobMapper.countSearch", radiusCount);
    JobCursor scanEnd = PerfData.scanEnd(c, JobSort.latest);
    for (String type : List.of("all", "title", "content", "poster")) {
      Map<String, Object> list = jobList(null, null, null, latest, today);
      list.put("keyword", "세부");
      list.put("searchType", type);
      list.put("scanEnd", scanEnd);
      Map<String, Object> count = jobFilter(null, null, null);
      count.put("keyword", "세부");
      count.put("searchType", type);
      count.put("scanEnd", scanEnd);
      query(c, "F/keyword list " + type, "JobMapper.search", list);
      query(c, "F/keyword count " + type, "JobMapper.countSearch", count);
    }

    Map<String, Object> grade = new HashMap<>();
    grade.put("memberIds", List.of(viewerId));
    grade.put("targetDate", target);
    grade.put("since", target.minusDays(364));
    query(c, "B/grade findStatsByIds one member", "GradeMapper.findStatsByIds", grade);
  }

  private void query(Connection c, String label, String statement, Map<String, Object> params)
      throws SQLException {
    Configuration configuration = sqlSessionFactory.getConfiguration();
    String id =
        configuration.getMappedStatementNames().stream()
            .filter(name -> name.endsWith("." + statement))
            .findFirst()
            .orElseThrow();
    BoundSql bound = configuration.getMappedStatement(id).getBoundSql(params);
    String sql = bound.getSql();
    List<Object> args = new ArrayList<>();
    for (ParameterMapping mapping : bound.getParameterMappings()) {
      String property = mapping.getProperty();
      args.add(
          bound.hasAdditionalParameter(property)
              ? bound.getAdditionalParameter(property)
              : configuration.newMetaObject(params).getValue(property));
    }
    boolean write = sql.trim().regionMatches(true, 0, "INSERT", 0, 6);
    out.append("\n## ").append(label).append(" (").append(statement).append(")\n");
    out.append("sql ").append(sql.replaceAll("\\s+", " ").trim()).append('\n');
    out.append("args ").append(args).append('\n');
    for (Map<String, Object> row : explain(c, sql, args)) {
      out.append("explain ").append(row).append('\n');
    }
    execute(c, sql, args, write);
    long handlerBase = handlerOfSelectOne(c);
    long bufferBase = bufferPoolOfSelectOne(c);
    try (Statement flush = c.createStatement()) {
      flush.execute("FLUSH STATUS");
    }
    long bufferBefore = scalar(c, BUFFER_POOL, Long.class);
    long rows = execute(c, sql, args, write);
    long handler = scalar(c, HANDLER_SUM, Long.class) - handlerBase;
    long buffer = scalar(c, BUFFER_POOL, Long.class) - bufferBefore - bufferBase;
    List<Double> millis = new ArrayList<>();
    for (int i = 0; i < TIMING_RUNS; i++) {
      long start = System.nanoTime();
      execute(c, sql, args, write);
      millis.add((System.nanoTime() - start) / 1_000_000.0);
    }
    millis.sort(null);
    out.append("result_rows ").append(rows).append('\n');
    out.append("handler_read_sum ").append(handler).append('\n');
    out.append("buffer_pool_read_requests ").append(buffer).append('\n');
    out.append(
        String.format(
            "time_ms_median %.2f min %.2f max %.2f%n",
            millis.get(TIMING_RUNS / 2), millis.getFirst(), millis.getLast()));
    emptyBufferPool(c);
    long pagesBefore = scalar(c, DISK_PAGES, Long.class);
    long start = System.nanoTime();
    execute(c, sql, args, write);
    double cold = (System.nanoTime() - start) / 1_000_000.0;
    out.append(
        String.format(
            "cold_ms %.2f pages_from_disk %d%n",
            cold, scalar(c, DISK_PAGES, Long.class) - pagesBefore));
  }

  private void emptyBufferPool(Connection c) throws SQLException {
    long size = scalar(c, "SELECT @@innodb_buffer_pool_size", Long.class);
    for (long target : List.of(EMPTY_POOL_BYTES, size)) {
      try (Statement statement = c.createStatement()) {
        statement.execute("SET GLOBAL innodb_buffer_pool_size = " + target);
      }
      await()
          .atMost(Duration.ofMinutes(2))
          .pollInterval(Duration.ofMillis(20))
          .until(() ->
              scalar(c, "SELECT @@innodb_buffer_pool_size", Long.class) == target
                  && scalar(c, RESIZE_STATUS, String.class).startsWith("Completed"));
    }
  }

  private long handlerOfSelectOne(Connection c) throws SQLException {
    try (Statement flush = c.createStatement()) {
      flush.execute("FLUSH STATUS");
      flush.execute("SELECT 1");
    }
    return scalar(c, HANDLER_SUM, Long.class);
  }

  private long bufferPoolOfSelectOne(Connection c) throws SQLException {
    long before = scalar(c, BUFFER_POOL, Long.class);
    try (Statement statement = c.createStatement()) {
      statement.execute("SELECT 1");
    }
    return scalar(c, BUFFER_POOL, Long.class) - before;
  }

  private static long execute(Connection c, String sql, List<Object> args, boolean write)
      throws SQLException {
    try (PreparedStatement ps = c.prepareStatement(sql)) {
      bind(ps, args);
      if (write) {
        return ps.executeUpdate();
      }
      long count = 0;
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          count++;
        }
      }
      return count;
    }
  }

  private static List<Map<String, Object>> explain(Connection c, String sql, List<Object> args)
      throws SQLException {
    List<Map<String, Object>> rows = new ArrayList<>();
    try (PreparedStatement ps = c.prepareStatement("EXPLAIN " + sql)) {
      bind(ps, args);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          for (String column :
              List.of("id", "select_type", "table", "type", "key", "rows", "Extra")) {
            row.put(column, rs.getObject(column));
          }
          rows.add(row);
        }
      }
    }
    return rows;
  }

  private static void bind(PreparedStatement ps, List<Object> args) throws SQLException {
    for (int i = 0; i < args.size(); i++) {
      ps.setObject(i + 1, args.get(i));
    }
  }

  private void runBatch(Connection c, LocalDate target) throws SQLException {
    try (Statement statement = c.createStatement()) {
      statement.execute("TRUNCATE TABLE performance_schema.events_statements_summary_by_digest");
    }
    out.append("\n## batch targetDate ").append(target).append('\n');
    launcher.run(target);
    await()
        .atMost(BATCH_WAIT)
        .pollInterval(Duration.ofSeconds(2))
        .until(() ->
            jobRepository.findRunningJobExecutions(DailyBatchLauncher.JOB_NAME).isEmpty()
                && batchTaskExecutor.getActiveCount() == 0);
    for (Map<String, Object> row :
        rows(
            c,
            "SELECT step_name, status, read_count, write_count, commit_count, read_skip_count, write_skip_count,"
                + " ROUND(TIMESTAMPDIFF(MICROSECOND, start_time, end_time) / 1000) AS ms"
                + " FROM BATCH_STEP_EXECUTION ORDER BY step_execution_id")) {
      out.append("step ").append(row).append('\n');
    }
    out.append("\n## digests (batch run, by count)\n");
    for (Map<String, Object> row :
        rows(
            c,
            "SELECT COUNT_STAR AS cnt, SUM_ROWS_EXAMINED AS examined,"
                + " ROUND(SUM_TIMER_WAIT / 1000000000) AS ms, DIGEST_TEXT AS text"
                + " FROM performance_schema.events_statements_summary_by_digest"
                + " WHERE SCHEMA_NAME IS NOT NULL ORDER BY COUNT_STAR DESC LIMIT 40")) {
      out.append("digest ")
          .append(row.get("cnt"))
          .append(" examined ")
          .append(row.get("examined"))
          .append(" ms ")
          .append(row.get("ms"))
          .append(' ')
          .append(String.valueOf(row.get("text")).replaceAll("\\s+", " "))
          .append('\n');
    }
  }

  private static Map<String, Object> jobFilter(String region, LocalDate from, LocalDate to) {
    Map<String, Object> params = new HashMap<>();
    params.put("regionCodes", region == null ? null : List.of(region));
    params.put("dateFrom", from);
    params.put("dateTo", to);
    params.put("limit", CountedCursorPage.TOTAL_MAX);
    return params;
  }

  private static Map<String, Object> withViewer(Map<String, Object> params, long viewerId) {
    params.put("viewerId", viewerId);
    return params;
  }

  private static Map<String, Object> jobList(
      String region, LocalDate from, LocalDate to, String orderBy, LocalDate today) {
    Map<String, Object> params = jobFilter(region, from, to);
    params.put("orderBy", orderBy);
    params.put("today", today);
    params.put("limit", 20);
    params.put("offset", 0L);
    return params;
  }

  private static Map<String, Object> seekerParams(long viewerId, LocalDate today) {
    Map<String, Object> params = new HashMap<>();
    params.put("viewerId", viewerId);
    params.put("today", today);
    params.put("limit", 20);
    return params;
  }

  private static Map<String, Object> location() {
    JobSearchLocation box = JobSearchLocation.of(37.5, 127.0, JobSearchLocation.DEFAULT_RADIUS_KM);
    Map<String, Object> location = new HashMap<>();
    location.put("lat", box.lat());
    location.put("lng", box.lng());
    location.put("radiusKm", box.radiusKm());
    location.put("minLat", box.minLat());
    location.put("maxLat", box.maxLat());
    location.put("minLng", box.minLng());
    location.put("maxLng", box.maxLng());
    return location;
  }

  private static <T> T scalar(Connection c, String sql, Class<T> type) throws SQLException {
    try (Statement statement = c.createStatement();
        ResultSet rs = statement.executeQuery(sql)) {
      rs.next();
      return rs.getObject(1, type);
    }
  }

  private static List<Map<String, Object>> rows(Connection c, String sql) throws SQLException {
    List<Map<String, Object>> rows = new ArrayList<>();
    try (Statement statement = c.createStatement();
        ResultSet rs = statement.executeQuery(sql)) {
      ResultSetMetaData meta = rs.getMetaData();
      while (rs.next()) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
          row.put(meta.getColumnLabel(i), rs.getObject(i));
        }
        rows.add(row);
      }
    }
    return rows;
  }
}
