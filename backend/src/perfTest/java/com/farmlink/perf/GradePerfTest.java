package com.farmlink.perf;

import static org.awaitility.Awaitility.await;

import com.farmlink.batch.service.DailyBatchLauncher;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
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
class GradePerfTest {

  private static final Duration BATCH_WAIT = Duration.ofMinutes(60);
  private static final long PROBE_WAIT_MS = 3;

  @Autowired DataSource dataSource;
  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;

  private final StringBuilder out = new StringBuilder();

  @Test
  @DisplayName("GRADE step 측정: 등급을 초기화하고 일일 Job을 다시 돌려 step 시간, 쿼리 수, 등급 결과 해시를 낸다")
  void measureGrade() throws Exception {
    int repeat = Integer.parseInt(System.getenv().getOrDefault("PERF_REPEAT", "3"));
    boolean probe = "1".equals(System.getenv("PERF_PROBE"));
    String label = System.getenv().getOrDefault("PERF_LABEL", "unlabeled");
    try (Connection c = dataSource.getConnection()) {
      if (scalar(c, "SELECT COUNT(*) FROM member WHERE email LIKE 'perf-worker%'") == 0) {
        for (String script : List.of("db/perf/job_post_10k.sql", "db/perf/baseline_850k.sql")) {
          ScriptUtils.executeSqlScript(c, new ClassPathResource(script));
        }
      }
      LocalDate target = LocalDate.now().minusDays(1);
      out.append("label ").append(label).append(" targetDate ").append(target).append('\n');
      runJob(c, target);
      for (int i = 1; i <= repeat; i++) {
        resetGrades(c);
        try (Statement s = c.createStatement()) {
          s.execute("TRUNCATE TABLE performance_schema.events_statements_summary_by_digest");
        }
        List<Long> waits = probe ? runWithProbe(c, target) : runJob(c, target);
        out.append("\n## run ").append(i).append('\n');
        appendGradeStep(c);
        appendDigests(c);
        out.append("hash ").append(gradeHash(c)).append('\n');
        if (probe) {
          appendWaits(waits);
        }
      }
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-grade"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve(label + ".txt"), out.toString());
  }

  private List<Long> runWithProbe(Connection c, LocalDate target) throws Exception {
    List<Long> waits = Collections.synchronizedList(new ArrayList<>());
    AtomicBoolean stop = new AtomicBoolean();
    AtomicLong probes = new AtomicLong();
    long maxId = scalar(c, "SELECT MAX(id) FROM member");
    String url = c.getMetaData().getURL();
    Thread prober =
        new Thread(() -> {
          try (Connection p = DriverManager.getConnection(url, "root", "root")) {
            p.setAutoCommit(true);
            while (!stop.get()) {
              long id = ThreadLocalRandom.current().nextLong(1, maxId + 1);
              long start = System.nanoTime();
              try (Statement s = p.createStatement()) {
                s.execute("SELECT id FROM member WHERE id = " + id + " FOR UPDATE");
              }
              long ms = (System.nanoTime() - start) / 1_000_000;
              if (ms >= PROBE_WAIT_MS) {
                waits.add(ms);
              }
              probes.incrementAndGet();
            }
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
    prober.start();
    try {
      runJob(c, target);
    } finally {
      stop.set(true);
      prober.join();
    }
    waits.add(-probes.get());
    return waits;
  }

  private void appendWaits(List<Long> waits) {
    List<Long> sorted = new ArrayList<>(waits.stream().filter(w -> w >= 0).toList());
    Collections.sort(sorted);
    out.append("probe total ")
        .append(-waits.stream().filter(w -> w < 0).findFirst().orElse(0L))
        .append(" waits>=")
        .append(PROBE_WAIT_MS)
        .append("ms count ")
        .append(sorted.size());
    if (!sorted.isEmpty()) {
      out.append(" p50 ")
          .append(sorted.get(sorted.size() / 2))
          .append(" p95 ")
          .append(sorted.get(sorted.size() * 95 / 100))
          .append(" max ")
          .append(sorted.getLast());
    }
    out.append('\n');
  }

  private List<Long> runJob(Connection c, LocalDate target) throws SQLException {
    launcher.run(target);
    await()
        .atMost(BATCH_WAIT)
        .pollInterval(Duration.ofSeconds(1))
        .until(() ->
            jobRepository.findRunningJobExecutions(DailyBatchLauncher.JOB_NAME).isEmpty()
                && batchTaskExecutor.getActiveCount() == 0);
    return List.of();
  }

  private void resetGrades(Connection c) throws SQLException {
    try (Statement s = c.createStatement()) {
      s.execute("UPDATE member SET grade_code = 'SPROUT', grade_locked_until = NULL");
      s.execute("DELETE FROM grade_history");
      s.execute("DELETE FROM notification WHERE type IN ('GRADE_UP', 'GRADE_DOWN')");
    }
  }

  private void appendGradeStep(Connection c) throws SQLException {
    for (Map<String, Object> row :
        rows(
            c,
            "SELECT step_name, status, read_count, write_count, commit_count,"
                + " ROUND(TIMESTAMPDIFF(MICROSECOND, start_time, end_time) / 1000) AS ms"
                + " FROM BATCH_STEP_EXECUTION WHERE step_name = 'GRADE'"
                + " ORDER BY step_execution_id DESC LIMIT 1")) {
      out.append("step ").append(row).append('\n');
    }
  }

  private void appendDigests(Connection c) throws SQLException {
    for (Map<String, Object> row :
        rows(
            c,
            "SELECT COUNT_STAR AS cnt, SUM_ROWS_EXAMINED AS examined,"
                + " ROUND(SUM_TIMER_WAIT / 1000000000) AS ms, DIGEST_TEXT AS text"
                + " FROM performance_schema.events_statements_summary_by_digest"
                + " WHERE SCHEMA_NAME IS NOT NULL ORDER BY COUNT_STAR DESC LIMIT 25")) {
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

  private String gradeHash(Connection c) throws SQLException {
    try (Statement s = c.createStatement();
        ResultSet rs =
            s.executeQuery(
                "SELECT COUNT(*), MD5(GROUP_CONCAT(CONCAT(id, ':', grade_code) ORDER BY id))"
                    + " FROM member WHERE grade_code <> 'SPROUT'")) {
      rs.next();
      long history = scalar(c, "SELECT COUNT(*) FROM grade_history");
      long notifications =
          scalar(c, "SELECT COUNT(*) FROM notification WHERE type IN ('GRADE_UP', 'GRADE_DOWN')");
      return "changed="
          + rs.getLong(1)
          + " md5="
          + rs.getString(2)
          + " history="
          + history
          + " notifications="
          + notifications;
    }
  }

  private static long scalar(Connection c, String sql) throws SQLException {
    try (Statement s = c.createStatement();
        ResultSet rs = s.executeQuery(sql)) {
      rs.next();
      return rs.getLong(1);
    }
  }

  private static List<Map<String, Object>> rows(Connection c, String sql) throws SQLException {
    List<Map<String, Object>> rows = new ArrayList<>();
    try (Statement s = c.createStatement();
        ResultSet rs = s.executeQuery(sql)) {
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
