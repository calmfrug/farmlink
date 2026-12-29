package com.farmlink.perf;

import static org.awaitility.Awaitility.await;

import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.member.dto.UpdateMemberRequest;
import com.farmlink.member.service.MemberService;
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
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(
    properties = {
      "ADMIN_EMAIL=",
      "ADMIN_PASSWORD=",
      "spring.datasource.username=root",
      "spring.datasource.password=root",
      "farmlink.upload-dir=build/perf-uploads"
    })
class GradePerfTest {

  private static final Duration BATCH_WAIT = Duration.ofMinutes(60);
  private static final long POLL_MS = 5;
  private static final long SLOW_USER_MICROS = 500_000;
  private static final List<String> STATUS_NAMES =
      List.of(
          "Questions",
          "Com_commit",
          "Bytes_sent",
          "Bytes_received",
          "Innodb_rows_read",
          "Innodb_row_lock_waits",
          "Innodb_row_lock_time");
  private static final List<String> LOCK_METRICS =
      List.of("lock_row_lock_waits", "lock_row_lock_time", "lock_row_lock_time_max");

  @Autowired DataSource dataSource;
  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired MemberService memberService;
  @Autowired LockHoldRecorder lockHolds;

  private record LockHold(int rows, long micros) {}

  @DynamicPropertySource
  static void delayedDatabase(DynamicPropertyRegistry registry) {
    String url =
        DelayProxy.route(
            System.getenv("PERF_JDBC_URL"),
            Long.parseLong(System.getenv().getOrDefault("PERF_DELAY_US", "-1")));
    registry.add("spring.datasource.url", () -> url);
  }

  @TestConfiguration
  static class LockHoldConfig {
    @Bean
    LockHoldRecorder lockHoldRecorder() {
      return new LockHoldRecorder();
    }
  }

  @Intercepts(
      @Signature(
          type = Executor.class,
          method = "query",
          args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}))
  static class LockHoldRecorder implements Interceptor {
    private final Queue<LockHold> holds = new ConcurrentLinkedQueue<>();

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
      MappedStatement statement = (MappedStatement) invocation.getArgs()[0];
      if (!statement.getId().endsWith(".lockGradeRowsForUpdate")) {
        return invocation.proceed();
      }
      if (TransactionSynchronizationManager.hasResource(this)) {
        return invocation.proceed();
      }
      long start = System.nanoTime();
      Object result = invocation.proceed();
      int rows = ((List<?>) result).size();
      TransactionSynchronizationManager.bindResource(this, Boolean.TRUE);
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
              TransactionSynchronizationManager.unbindResourceIfPossible(LockHoldRecorder.this);
              holds.add(new LockHold(rows, (System.nanoTime() - start) / 1_000));
            }
          });
      return result;
    }
  }

  private final StringBuilder out = new StringBuilder();
  private long changedMember;

  private static final class Window {
    volatile boolean open;
    volatile boolean done;
    Map<String, Long> before = new LinkedHashMap<>();
    Map<String, Long> after = new LinkedHashMap<>();
    Map<String, Long> metrics = new LinkedHashMap<>();
    List<Map<String, Object>> digests = List.of();
    List<Long> txMicros = List.of();
    DelayProxy.Totals proxyBefore;
    DelayProxy.Totals proxy;
    long polls;
    volatile Throwable error;
  }

  @Test
  @DisplayName("GRADE step 측정: 등급을 초기화하고 일일 Job을 다시 돌려 step 시간, 쿼리 수, 서버 실행 시간, 등급 결과 해시를 낸다")
  void measureGrade() throws Exception {
    int repeat = Integer.parseInt(System.getenv().getOrDefault("PERF_REPEAT", "3"));
    long userIntervalMs = Long.parseLong(System.getenv().getOrDefault("PERF_USER_MS", "0"));
    String label = System.getenv().getOrDefault("PERF_LABEL", "unlabeled");
    boolean daily = System.getenv("PERF_DAILY") != null;
    boolean noReset = daily || System.getenv("PERF_NORESET") != null;
    try (Connection c = dataSource.getConnection()) {
      if (scalar(c, "SELECT COUNT(*) FROM member WHERE email LIKE 'perf-worker%'") == 0) {
        int disputes =
            Integer.parseInt(
                System.getenv()
                    .getOrDefault("PERF_DISPUTES", String.valueOf(PerfData.DEFAULT_DISPUTES)));
        PerfData.seed(c, PerfData.DEFAULT_POSTS, disputes);
      }
      LocalDate target = LocalDate.now().minusDays(1);
      out.append("label ").append(label).append(" targetDate ").append(target).append('\n');
      enableTransactionHistory(c);
      appendRoundTrip(c);
      for (int i = 0; i <= repeat; i++) {
        if (i > 0 && !noReset) {
          changedMember = middleChangedMember(c);
          resetGrades(c);
        }
        measureOnce(c, daily ? target.minusDays(repeat - i) : target, i, userIntervalMs);
      }
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-grade"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve(label + ".txt"), out.toString());
  }

  private void measureOnce(Connection c, LocalDate target, int run, long userIntervalMs)
      throws Exception {
    long lastStepId =
        scalar(c, "SELECT COALESCE(MAX(step_execution_id), 0) FROM BATCH_STEP_EXECUTION");
    lockHolds.holds.clear();
    String url = System.getenv("PERF_JDBC_URL");
    Window window = new Window();
    AtomicBoolean stop = new AtomicBoolean();
    List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
    List<Long> failed = Collections.synchronizedList(new ArrayList<>());
    List<Long> slow = Collections.synchronizedList(new ArrayList<>());
    Thread observer = new Thread(() -> observe(url, lastStepId, window, stop));
    observer.start();
    List<Thread> users = List.of();
    if (userIntervalMs > 0) {
      List<Long> ids = memberIds(c);
      int threads = Integer.parseInt(System.getenv().getOrDefault("PERF_USER_THREADS", "1"));
      users = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        Thread user =
            new Thread(
                () -> userRequests(ids, window, stop, userIntervalMs, latencies, failed, slow));
        user.start();
        users.add(user);
      }
    }
    boolean holdLock = System.getenv("PERF_HOLD_LOCK") != null;
    Connection holder = null;
    try {
      if (holdLock) {
        List<Long> ids = memberIds(c);
        holder = DriverManager.getConnection(url, "root", "root");
        holder.setAutoCommit(false);
        long held = changedMember > 0 ? changedMember : ids.get(ids.size() / 2);
        scalar(holder, "SELECT id FROM member WHERE id = " + held + " FOR UPDATE");
        out.append("lock held member ").append(held).append('\n');
      }
      runJob(target);
    } finally {
      if (holder != null) {
        holder.rollback();
        holder.close();
      }
      stop.set(true);
      observer.join();
      for (Thread user : users) {
        user.join();
      }
    }
    if (window.error != null) {
      throw new IllegalStateException(window.error);
    }
    out.append("\n## run ").append(run == 0 ? "0 (첫 실행, 워밍업 없음)" : run).append('\n');
    out.append("job targetDate ").append(target).append('\n');
    appendGradeStep(c);
    appendJobSteps(c);
    appendLockHolds(List.copyOf(lockHolds.holds));
    appendWindow(window);
    if (userIntervalMs > 0) {
      appendUser(latencies, failed.size());
      out.append("user failed_members ")
          .append(failed)
          .append(" slow_members ")
          .append(slow)
          .append('\n');
    }
    out.append("hash ").append(gradeHash(c)).append('\n');
  }

  private void observe(String url, long lastStepId, Window w, AtomicBoolean stop) {
    try (Connection o = DriverManager.getConnection(url, "root", "root")) {
      long stepId = 0;
      while (stepId == 0 && !stop.get()) {
        stepId =
            scalar(
                o,
                "SELECT COALESCE(MAX(step_execution_id), 0) AS poller_marker FROM"
                    + " BATCH_STEP_EXECUTION WHERE step_name = 'GRADE' AND step_execution_id > "
                    + lastStepId);
        if (stepId == 0) {
          Thread.sleep(POLL_MS);
        }
      }
      if (stepId == 0) {
        return;
      }
      try (Statement s = o.createStatement()) {
        s.execute("TRUNCATE TABLE performance_schema.events_statements_summary_by_digest");
        s.execute("SET GLOBAL innodb_monitor_reset = 'lock_row_lock_time_max'");
        s.execute("TRUNCATE TABLE performance_schema.events_transactions_history_long");
      }
      Map<String, Long> metricsBefore = lockMetrics(o);
      w.before = status(o);
      w.proxyBefore = DelayProxy.totals();
      w.open = true;
      while (true) {
        String st =
            string(
                o,
                "SELECT status AS poller_marker FROM BATCH_STEP_EXECUTION WHERE"
                    + " step_execution_id = "
                    + stepId);
        w.polls++;
        if (!"STARTING".equals(st) && !"STARTED".equals(st)) {
          break;
        }
        Thread.sleep(POLL_MS);
      }
      w.open = false;
      w.proxy = DelayProxy.totals().minus(w.proxyBefore);
      w.after = status(o);
      Map<String, Long> metricsAfter = lockMetrics(o);
      for (String name : LOCK_METRICS) {
        long base = name.endsWith("_max") ? 0 : metricsBefore.get(name);
        w.metrics.put(name, metricsAfter.get(name) - base);
      }
      w.txMicros = chunkTransactionMicros(o);
      w.digests =
          rows(
              o,
              "SELECT COUNT_STAR AS cnt, SUM_ROWS_EXAMINED AS examined,"
                  + " ROUND(SUM_TIMER_WAIT / 1000000000, 1) AS ms,"
                  + " ROUND(AVG_TIMER_WAIT / 1000000000, 2) AS avg_ms,"
                  + " ROUND(QUANTILE_95 / 1000000000, 2) AS p95_ms,"
                  + " ROUND(QUANTILE_99 / 1000000000, 2) AS p99_ms,"
                  + " ROUND(MAX_TIMER_WAIT / 1000000000, 2) AS max_ms, DIGEST_TEXT AS text"
                  + " FROM performance_schema.events_statements_summary_by_digest"
                  + " WHERE SCHEMA_NAME IS NOT NULL AND DIGEST_TEXT NOT LIKE '%poller_marker%'"
                  + " AND DIGEST_TEXT NOT LIKE '%GLOBAL STATUS%'"
                  + " AND DIGEST_TEXT NOT LIKE '%INNODB_METRICS%'"
                  + " AND DIGEST_TEXT NOT LIKE '%events_statements_summary_by_digest%'"
                  + " ORDER BY COUNT_STAR DESC");
      w.done = true;
    } catch (Exception e) {
      w.error = e;
    } finally {
      w.open = false;
    }
  }

  private void userRequests(
      List<Long> ids,
      Window w,
      AtomicBoolean stop,
      long intervalMs,
      List<Long> latencies,
      List<Long> failed,
      List<Long> slow) {
    try {
      while (!stop.get()) {
        if (!w.open) {
          Thread.sleep(1);
          continue;
        }
        long id = ids.get(ThreadLocalRandom.current().nextInt(ids.size()));
        long start = System.nanoTime();
        try {
          memberService.updateMe(id, new UpdateMemberRequest(null, null, null));
          long micros = (System.nanoTime() - start) / 1_000;
          latencies.add(micros);
          if (micros > SLOW_USER_MICROS) {
            slow.add(id);
          }
        } catch (RuntimeException e) {
          failed.add(id);
        }
        Thread.sleep(intervalMs);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private long middleChangedMember(Connection c) throws SQLException {
    long changed = scalar(c, "SELECT COUNT(DISTINCT member_id) FROM grade_history");
    return changed == 0
        ? 0
        : scalar(
            c,
            "SELECT DISTINCT member_id FROM grade_history ORDER BY member_id LIMIT 1 OFFSET "
                + changed / 2);
  }

  private List<Long> memberIds(Connection c) throws SQLException {
    List<Long> ids = new ArrayList<>();
    try (Statement s = c.createStatement();
        ResultSet rs =
            s.executeQuery(
                "SELECT id FROM member WHERE member_type = 'USER' AND status = 'ACTIVE'")) {
      while (rs.next()) {
        ids.add(rs.getLong(1));
      }
    }
    return ids;
  }

  private Map<String, Long> status(Connection o) throws SQLException {
    Map<String, Long> map = new LinkedHashMap<>();
    try (Statement s = o.createStatement();
        ResultSet rs = s.executeQuery("SHOW GLOBAL STATUS")) {
      while (rs.next()) {
        if (STATUS_NAMES.contains(rs.getString(1))) {
          map.put(rs.getString(1), Long.parseLong(rs.getString(2)));
        }
      }
    }
    return map;
  }

  private Map<String, Long> lockMetrics(Connection o) throws SQLException {
    Map<String, Long> map = new LinkedHashMap<>();
    try (Statement s = o.createStatement();
        ResultSet rs =
            s.executeQuery(
                "SELECT NAME, COUNT FROM information_schema.INNODB_METRICS WHERE NAME LIKE"
                    + " 'lock_row_lock%'")) {
      while (rs.next()) {
        map.put(rs.getString(1), rs.getLong(2));
      }
    }
    return map;
  }

  private void appendWindow(Window w) {
    long statements = 0;
    double serverMs = 0;
    for (Map<String, Object> row : w.digests) {
      statements += ((Number) row.get("cnt")).longValue();
      serverMs += ((Number) row.get("ms")).doubleValue();
    }
    out.append("window poll_queries ").append(w.polls).append('\n');
    for (String name : STATUS_NAMES) {
      out.append("window status ")
          .append(name)
          .append(" delta ")
          .append(w.after.get(name) - w.before.get(name))
          .append('\n');
    }
    out.append("window proxy round_trips ")
        .append(w.proxy.roundTrips())
        .append(" database_ms ")
        .append(w.proxy.databaseNanos() / 1_000_000)
        .append(" late_ms ")
        .append(w.proxy.lateNanos() / 1_000_000)
        .append('\n');
    out.append("window innodb_metrics ").append(w.metrics).append('\n');
    out.append("window digest_statements ")
        .append(statements)
        .append(" server_ms ")
        .append(Math.round(serverMs))
        .append('\n');
    appendTransactions(w.txMicros);
    int shown = 0;
    for (Map<String, Object> row : w.digests) {
      if (shown++ >= 30) {
        break;
      }
      out.append("digest ")
          .append(row.get("cnt"))
          .append(" examined ")
          .append(row.get("examined"))
          .append(" ms ")
          .append(row.get("ms"))
          .append(" avg ")
          .append(row.get("avg_ms"))
          .append(" p95 ")
          .append(row.get("p95_ms"))
          .append(" p99 ")
          .append(row.get("p99_ms"))
          .append(" max ")
          .append(row.get("max_ms"))
          .append(' ')
          .append(String.valueOf(row.get("text")).replaceAll("\\s+", " "))
          .append('\n');
    }
  }

  private void enableTransactionHistory(Connection c) throws SQLException {
    try (Statement s = c.createStatement()) {
      s.execute(
          "UPDATE performance_schema.setup_consumers SET ENABLED = 'YES' WHERE NAME IN"
              + " ('events_transactions_current', 'events_transactions_history_long')");
      s.execute(
          "UPDATE performance_schema.setup_instruments SET ENABLED = 'YES', TIMED = 'YES'"
              + " WHERE NAME = 'transaction'");
    }
  }

  private List<Long> chunkTransactionMicros(Connection o) throws SQLException {
    List<Long> micros = new ArrayList<>();
    try (Statement s = o.createStatement();
        ResultSet rs =
            s.executeQuery(
                "SELECT TIMER_WAIT / 1000000 FROM performance_schema.events_transactions_history_long"
                    + " WHERE AUTOCOMMIT = 'NO' AND THREAD_ID <> (SELECT THREAD_ID FROM"
                    + " performance_schema.threads WHERE PROCESSLIST_ID = CONNECTION_ID())")) {
      while (rs.next()) {
        micros.add(Math.round(rs.getDouble(1)));
      }
    }
    Collections.sort(micros);
    return micros;
  }

  private void appendTransactions(List<Long> sortedMicros) {
    if (sortedMicros.isEmpty()) {
      out.append("tx count 0\n");
      return;
    }
    out.append("tx count ")
        .append(sortedMicros.size())
        .append(" sum_ms ")
        .append(Math.round(sortedMicros.stream().mapToLong(Long::longValue).sum() / 1000.0))
        .append(" p50_ms ")
        .append(sortedMicros.get(sortedMicros.size() / 2) / 1000.0)
        .append(" p95_ms ")
        .append(sortedMicros.get(sortedMicros.size() * 95 / 100) / 1000.0)
        .append(" max_ms ")
        .append(sortedMicros.getLast() / 1000.0)
        .append(" gt20ms ")
        .append(sortedMicros.stream().filter(v -> v > 20_000).count())
        .append(" gt50ms ")
        .append(sortedMicros.stream().filter(v -> v > 50_000).count())
        .append('\n');
  }

  private void appendLockHolds(List<LockHold> holds) {
    List<Long> sorted = holds.stream().map(LockHold::micros).sorted().toList();
    out.append("lock_hold count ")
        .append(sorted.size())
        .append(" rows ")
        .append(holds.stream().mapToLong(LockHold::rows).sum());
    if (!sorted.isEmpty()) {
      out.append(" sum_ms ")
          .append(Math.round(sorted.stream().mapToLong(Long::longValue).sum() / 1000.0))
          .append(" p50_ms ")
          .append(sorted.get(sorted.size() / 2) / 1000.0)
          .append(" p95_ms ")
          .append(sorted.get(sorted.size() * 95 / 100) / 1000.0)
          .append(" max_ms ")
          .append(sorted.getLast() / 1000.0)
          .append(" member_ms ")
          .append(Math.round(holds.stream().mapToLong(h -> h.rows() * h.micros()).sum() / 1000.0));
    }
    out.append('\n');
  }

  private void appendJobSteps(Connection c) throws SQLException {
    for (Map<String, Object> row :
        rows(
            c,
            "SELECT step_name, status FROM BATCH_STEP_EXECUTION WHERE job_execution_id ="
                + " (SELECT MAX(job_execution_id) FROM BATCH_JOB_EXECUTION)"
                + " ORDER BY step_execution_id")) {
      out.append("job_step ").append(row).append('\n');
    }
  }

  private void appendRoundTrip(Connection c) throws SQLException {
    int n = 20_000;
    try (Statement s = c.createStatement()) {
      for (int i = 0; i < 2_000; i++) {
        s.executeQuery("SELECT 1").close();
      }
      long start = System.nanoTime();
      for (int i = 0; i < n; i++) {
        s.executeQuery("SELECT 1").close();
      }
      out.append("roundtrip SELECT 1 avg_us ")
          .append(Math.round((System.nanoTime() - start) / 1000.0 / n))
          .append(" n ")
          .append(n)
          .append('\n');
    }
  }

  private void appendUser(List<Long> latenciesMicros, long errors) {
    List<Long> sorted = new ArrayList<>(latenciesMicros);
    Collections.sort(sorted);
    out.append("user updateMe calls ").append(sorted.size()).append(" errors ").append(errors);
    if (!sorted.isEmpty()) {
      out.append(" client_us p50 ")
          .append(sorted.get(sorted.size() / 2))
          .append(" p95 ")
          .append(sorted.get(sorted.size() * 95 / 100))
          .append(" max ")
          .append(sorted.getLast());
    }
    out.append('\n');
  }

  private void runJob(LocalDate target) {
    launcher.run(target);
    await()
        .atMost(BATCH_WAIT)
        .pollInterval(Duration.ofSeconds(1))
        .until(() ->
            jobRepository.findRunningJobExecutions(DailyBatchLauncher.JOB_NAME).isEmpty()
                && batchTaskExecutor.getActiveCount() == 0);
  }

  private void resetGrades(Connection c) throws SQLException {
    try (Statement s = c.createStatement()) {
      s.execute(
          "UPDATE member SET grade_code = 'SPROUT', grade_locked_until = NULL"
              + " WHERE grade_code IS NOT NULL");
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

  private String gradeHash(Connection c) throws SQLException {
    try (Statement s = c.createStatement()) {
      s.execute("SET SESSION group_concat_max_len = 100000000");
      ResultSet rs =
          s.executeQuery(
              "SELECT SUM(grade_code <> 'SPROUT'),"
                  + " MD5(GROUP_CONCAT(CONCAT(id, ':', COALESCE(grade_code, '')) ORDER BY id))"
                  + " FROM member");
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

  private static String string(Connection c, String sql) throws SQLException {
    try (Statement s = c.createStatement();
        ResultSet rs = s.executeQuery(sql)) {
      return rs.next() ? rs.getString(1) : null;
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
