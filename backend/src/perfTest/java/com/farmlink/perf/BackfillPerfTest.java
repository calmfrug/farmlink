package com.farmlink.perf;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
class BackfillPerfTest {

  private static final int WARM_UP = 30;
  private static final int RUNS = 100;

  @Autowired ApplicationService applicationService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

  private final StringBuilder out = new StringBuilder();

  @Test
  @DisplayName("승계 측정: 대기자 수마다 지원 취소 한 번의 결과, SELECT 수, 시간을 낸다")
  void measure() throws Exception {
    out.append("waiting\tskipped first\taccepted position\tselects\tp50 ms\tp95 ms\n");
    for (int waiting : List.of(10, 50, 300, 3000)) {
      measure(waiting, 0);
      measure(waiting, waiting / 2);
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-backfill"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("backfill.txt"), out.toString());
  }

  private void measure(int waiting, int skipped) {
    String prefix = "bf%d-%d-".formatted(waiting, skipped);
    LocalDate freed = LocalDate.now().plusDays(10);
    LocalDate full = freed.plusDays(1);
    MemberFixture.insertMany(jdbc, prefix + "a", waiting / 2, "ACTIVE");
    long poster = MemberFixture.insertCounterpart(jdbc, prefix + "poster@farm.com");
    MemberFixture.insertMany(jdbc, prefix + "b", waiting / 4, "ACTIVE");
    long worker = MemberFixture.insertCounterpart(jdbc, prefix + "worker@farm.com");
    MemberFixture.insertMany(jdbc, prefix + "c", waiting - waiting / 2 - waiting / 4, "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "CLOSED", LocalDateTime.now(), List.of(freed, full));
    jdbc.update("UPDATE job_post SET headcount = 1 WHERE id = ?", job);
    JobFixture.fill(jdbc, job);
    long application = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED", List.of(freed));
    WorkScheduleFixture.pending(jdbc, application, worker, freed);
    jdbc.update(
        "INSERT INTO job_application (job_post_id, applicant_id, status, applied_at)"
            + " SELECT ?, id, 'APPLIED', '2026-12-01 09:00:00' FROM member"
            + " WHERE email LIKE ? AND id NOT IN (?, ?) ORDER BY id",
        job,
        prefix + "%",
        poster,
        worker);
    List<Long> waitingIds =
        jdbc.queryForList(
            "SELECT id FROM job_application WHERE job_post_id = ? AND status = 'APPLIED'"
                + " ORDER BY applied_at, id",
            Long.class,
            job);
    for (int i = 0; i < waitingIds.size(); i++) {
      insertDate(waitingIds.get(i), freed);
      if (i < skipped) {
        insertDate(waitingIds.get(i), full);
      }
    }
    jdbc.execute("ANALYZE TABLE member, job_application, job_application_date, job_post_date");

    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    long[] nanos = new long[RUNS];
    long[] selects = new long[1];
    int[] position = new int[1];
    for (int i = -WARM_UP; i < RUNS; i++) {
      int run = i;
      transaction.executeWithoutResult(tx -> {
        tx.setRollbackOnly();
        long before = selects();
        long start = System.nanoTime();
        applicationService.cancel(application, worker, null);
        long elapsed = System.nanoTime() - start;
        selects[0] = selects() - before;
        if (run >= 0) {
          nanos[run] = elapsed;
        }
        List<Long> accepted =
            jdbc.queryForList(
                "SELECT id FROM job_application WHERE job_post_id = ? AND status = 'ACCEPTED'",
                Long.class,
                job);
        position[0] = accepted.size() == 1 ? waitingIds.indexOf(accepted.getFirst()) + 1 : -1;
      });
    }
    Arrays.sort(nanos);
    out.append(
        "%d\t%d\t%d\t%d\t%.2f\t%.2f%n"
            .formatted(
                waiting,
                skipped,
                position[0],
                selects[0],
                nanos[RUNS / 2] / 1e6,
                nanos[RUNS * 95 / 100] / 1e6));
  }

  private void insertDate(long applicationId, LocalDate date) {
    jdbc.update(
        "INSERT INTO job_application_date (application_id, work_date) VALUES (?, ?)",
        applicationId,
        date);
  }

  private long selects() {
    Map<String, Object> row = jdbc.queryForMap("SHOW SESSION STATUS LIKE 'Com_select'");
    return Long.parseLong(row.get("Value").toString());
  }
}
