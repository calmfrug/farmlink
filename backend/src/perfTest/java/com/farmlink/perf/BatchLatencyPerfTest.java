package com.farmlink.perf;

import static org.awaitility.Awaitility.await;

import com.farmlink.batch.service.DailyBatchLauncher;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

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
class BatchLatencyPerfTest {

  private static final int ROUND_TRIPS = 5_000;

  @Autowired DataSource dataSource;
  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;

  @DynamicPropertySource
  static void delayedDatabase(DynamicPropertyRegistry registry) {
    String url =
        DelayProxy.route(
            System.getenv("PERF_JDBC_URL"),
            Long.parseLong(System.getenv().getOrDefault("PERF_DELAY_US", "-1")));
    registry.add("spring.datasource.url", () -> url);
  }

  @Test
  @DisplayName("앱과 DB 사이에 지연을 넣고 일일 Job을 한 번 돌려 step마다 시간을 낸다")
  void measureStepsWithDelay() throws Exception {
    StringBuilder out = new StringBuilder();
    try (Connection c = dataSource.getConnection();
        Statement s = c.createStatement()) {
      PerfData.seed(c, PerfData.DEFAULT_POSTS, PerfData.DEFAULT_DISPUTES);
      ScriptUtils.executeSqlScript(c, new ClassPathResource("db/perf/batch_targets.sql"));
      out.append("roundtrip_us ").append(roundTripMicros(s)).append('\n');
      long questions = questions(s);
      launcher.run(LocalDate.now().minusDays(1));
      await()
          .atMost(Duration.ofMinutes(30))
          .pollInterval(Duration.ofSeconds(1))
          .until(() ->
              jobRepository.findRunningJobExecutions(DailyBatchLauncher.JOB_NAME).isEmpty()
                  && batchTaskExecutor.getActiveCount() == 0);
      out.append("questions ").append(questions(s) - questions).append('\n');
      try (ResultSet rs =
          s.executeQuery(
              "SELECT step_name, status, read_count, write_count, commit_count,"
                  + " ROUND(TIMESTAMPDIFF(MICROSECOND, start_time, end_time) / 1000)"
                  + " FROM BATCH_STEP_EXECUTION ORDER BY step_execution_id")) {
        while (rs.next()) {
          out.append("step");
          for (int i = 1; i <= 6; i++) {
            out.append('\t').append(rs.getString(i));
          }
          out.append('\n');
        }
      }
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-latency"));
    Files.createDirectories(dir);
    Files.writeString(
        dir.resolve(System.getenv().getOrDefault("PERF_LABEL", "latency") + ".txt"),
        out.toString());
  }

  private static long roundTripMicros(Statement s) throws SQLException {
    for (int i = 0; i < ROUND_TRIPS; i++) {
      s.execute("SELECT 1");
    }
    long start = System.nanoTime();
    for (int i = 0; i < ROUND_TRIPS; i++) {
      s.execute("SELECT 1");
    }
    return (System.nanoTime() - start) / ROUND_TRIPS / 1_000;
  }

  private static long questions(Statement s) throws SQLException {
    try (ResultSet rs = s.executeQuery("SHOW GLOBAL STATUS LIKE 'Questions'")) {
      rs.next();
      return rs.getLong(2);
    }
  }
}
