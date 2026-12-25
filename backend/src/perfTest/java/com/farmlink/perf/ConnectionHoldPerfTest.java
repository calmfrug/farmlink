package com.farmlink.perf;

import com.farmlink.admin.service.ExcelExportService;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.zaxxer.hikari.HikariDataSource;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
class ConnectionHoldPerfTest {

  private static final int EXCEL_ROWS = 10_000;
  private static final int EXCEL_RUNS = 10;
  private static final int EXCEL_WARM_UP = 5;
  private static final int CANCEL_JOBS = 30;
  private static final int CANCEL_WARM_UP = 10;
  private static final long SAMPLE_NANOS = 200_000;

  @Autowired HikariDataSource dataSource;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired ExcelExportService excel;
  @Autowired ApplicationService applications;

  private final StringBuilder out = new StringBuilder();

  private interface Export {
    void run() throws Exception;
  }

  @Test
  @DisplayName("커넥션을 쥐는 시간 측정: 엑셀 10,000행을 만들 때와 수락된 지원이 있는 공고를 취소할 때")
  void measure() throws Exception {
    LocalDate today = jdbc.queryForObject("SELECT CURDATE()", LocalDate.class);
    long posterId = MemberFixture.insertCounterpart(jdbc, "hold-poster@farm.com");
    MemberFixture.insertMany(jdbc, "hold-member", EXCEL_ROWS - 1, "ACTIVE");
    long workerId = memberId("hold-member0@farm.com");
    long settledJob =
        JobFixture.insert(
            jdbc, posterId, "COMPLETED", today.minusDays(5).atStartOfDay(), List.of(today));
    SettlementFixture.insertMany(
        jdbc, settledJob, posterId, workerId, EXCEL_ROWS, today.atTime(1, 0));
    AdminMemberSearchRequest all = new AdminMemberSearchRequest(null, null, null, null, null);
    out.append("case\ttotal ms\tconnection ms\tstatements\n");
    excel("member excel", () -> excel.exportMembers(all, posterId, new ByteArrayOutputStream()));
    excel(
        "settlement excel",
        () -> excel.exportSettlements(today, today, posterId, new ByteArrayOutputStream()));
    for (int accepted : List.of(1, 10, 50)) {
      cancel(posterId, accepted, today);
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-hold"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("connection-hold.tsv"), out.toString());
  }

  private void excel(String name, Export export) throws Exception {
    double[] total = new double[EXCEL_RUNS];
    double[] held = new double[EXCEL_RUNS];
    for (int i = -EXCEL_WARM_UP; i < EXCEL_RUNS; i++) {
      AtomicBoolean running = new AtomicBoolean(true);
      CompletableFuture<Long> sampler = CompletableFuture.supplyAsync(() -> heldNanos(running));
      long start = System.nanoTime();
      export.run();
      long elapsed = System.nanoTime() - start;
      running.set(false);
      long heldNanos = sampler.get();
      if (i >= 0) {
        total[i] = elapsed / 1e6;
        held[i] = heldNanos / 1e6;
      }
    }
    out.append("%s\t%.1f\t%.1f\t-%n".formatted(name, median(total), median(held)));
  }

  private long heldNanos(AtomicBoolean running) {
    long held = 0;
    long last = System.nanoTime();
    while (running.get()) {
      LockSupport.parkNanos(SAMPLE_NANOS);
      long now = System.nanoTime();
      if (dataSource.getHikariPoolMXBean().getActiveConnections() > 0) {
        held += now - last;
      }
      last = now;
    }
    return held;
  }

  private void cancel(long posterId, int accepted, LocalDate today) {
    List<LocalDate> dates = List.of(today.minusDays(1), today.plusDays(1), today.plusDays(2));
    String prefix = "hold-worker" + accepted + "-";
    int jobs = CANCEL_JOBS + CANCEL_WARM_UP;
    MemberFixture.insertMany(jdbc, prefix, accepted * jobs, "ACTIVE");
    List<Long> workers =
        jdbc.queryForList(
            "SELECT id FROM member WHERE email LIKE ? ORDER BY id", Long.class, prefix + "%");
    long[] jobIds = new long[jobs];
    for (int i = 0; i < jobs; i++) {
      long jobId =
          JobFixture.insert(jdbc, posterId, "OPEN", today.minusDays(5).atStartOfDay(), dates);
      JobFixture.setAcceptedCount(jdbc, jobId, accepted);
      for (Long worker : workers.subList(i * accepted, (i + 1) * accepted)) {
        ApplicationFixture.insert(jdbc, jobId, worker, "ACCEPTED", dates);
      }
      jobIds[i] = jobId;
    }
    jdbc.update(
        "INSERT INTO work_schedule (application_id, worker_id, work_date, attendance, checkin_code)"
            + " SELECT a.id, a.applicant_id, d.work_date, 'PENDING', '0000' FROM job_application a"
            + " JOIN job_application_date d ON d.application_id = a.id"
            + " JOIN member m ON m.id = a.applicant_id WHERE m.email LIKE ?",
        prefix + "%");
    LocalDateTime now = today.atTime(12, 0);
    double[] millis = new double[CANCEL_JOBS];
    long statements = 0;
    for (int i = 0; i < jobs; i++) {
      long jobId = jobIds[i];
      long before = statements();
      long start = System.nanoTime();
      new TransactionTemplate(transactionManager)
          .executeWithoutResult(tx -> applications.cancelAllByJob(jobId, now, "측정", false));
      long elapsed = System.nanoTime() - start;
      if (i >= CANCEL_WARM_UP) {
        millis[i - CANCEL_WARM_UP] = elapsed / 1e6;
        statements = statements() - before;
      }
    }
    out.append(
        "cancel, %d accepted\t%.1f\t%.1f\t%d%n"
            .formatted(accepted, median(millis), median(millis), statements));
    out.append(
        "cancel, %d accepted, result\t%s%n"
            .formatted(
                accepted,
                jdbc.queryForList(
                    "SELECT CONCAT_WS('/', (SELECT COUNT(*) FROM job_application a JOIN member m"
                        + " ON m.id = a.applicant_id WHERE m.email LIKE ? AND a.status = 'CANCELED'"
                        + "), (SELECT COUNT(*) FROM work_schedule s JOIN member m ON m.id ="
                        + " s.worker_id WHERE m.email LIKE ? AND s.attendance = 'ATTENDED'),"
                        + " (SELECT COUNT(*) FROM settlement s JOIN member m ON m.id = s.worker_id"
                        + " WHERE m.email LIKE ?), (SELECT SUM(accepted_count) FROM job_post_date))",
                    String.class,
                    prefix + "%",
                    prefix + "%",
                    prefix + "%")));
  }

  private long statements() {
    return jdbc.queryForObject(
        "SHOW GLOBAL STATUS LIKE 'Questions'", (rs, rowNum) -> rs.getLong("Value"));
  }

  private long memberId(String email) {
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }

  private static double median(double[] values) {
    double[] sorted = values.clone();
    Arrays.sort(sorted);
    return sorted[sorted.length / 2];
  }
}
