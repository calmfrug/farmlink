package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doReturn;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ApplicationAutoAttendBundleTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate DUE_LAST = LocalDate.of(2031, 3, 28);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final Duration WAIT = Duration.ofSeconds(10);

  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

  private final JdbcTemplate other =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), dbUsername(), dbPassword()));
  private final JdbcTemplate root =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));

  private long poster;
  private int workerSeq;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "aat-poster@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'aat-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 한 묶음에 전부 PENDING, NO_SHOW만 남음, DISPUTED 포함, 같은 공고의 지원 둘, 같은 작업자의 다른 공고 지원을 섞어 처리해도 지원마다 근무·지원·정산 결과가 한 건씩 처리한 것과 같다")
  void mixedBundleMatchesSingleItemResults() {
    long w1 = worker();
    long w2 = worker();
    long w3 = worker();
    long w4 = worker();
    long w5 = worker();
    long w6 = worker();
    long jobAllPending = job(List.of(DUE_LAST.minusDays(2), DUE_LAST.minusDays(1), DUE_LAST));
    long appAllPending = accepted(jobAllPending, w1);
    for (LocalDate date : List.of(DUE_LAST.minusDays(2), DUE_LAST.minusDays(1), DUE_LAST)) {
      WorkScheduleFixture.pending(jdbc, appAllPending, w1, date);
    }
    long jobNoShowOnly = job(List.of(DUE_LAST));
    long appNoShowOnly = accepted(jobNoShowOnly, w2);
    WorkScheduleFixture.noShow(jdbc, appNoShowOnly, w2, DUE_LAST);
    long jobDisputed = job(List.of(DUE_LAST.minusDays(1), DUE_LAST));
    long appDisputed = accepted(jobDisputed, w3);
    WorkScheduleFixture.disputed(jdbc, appDisputed, w3, poster, DUE_LAST.minusDays(1));
    WorkScheduleFixture.pending(jdbc, appDisputed, w3, DUE_LAST);
    long jobShared = job(List.of(DUE_LAST));
    long appSharedCompleted = accepted(jobShared, w4);
    long appSharedNoShow = accepted(jobShared, w5);
    WorkScheduleFixture.pending(jdbc, appSharedCompleted, w4, DUE_LAST);
    WorkScheduleFixture.noShow(jdbc, appSharedNoShow, w5, DUE_LAST);
    LocalDate earlier = LocalDate.of(2031, 3, 20);
    long jobSameWorker = job(List.of(earlier));
    long appSameWorker = accepted(jobSameWorker, w1);
    WorkScheduleFixture.pending(jdbc, appSameWorker, w1, earlier);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx ->
            applicationService.autoAttend(
                List.of(
                    appAllPending,
                    appNoShowOnly,
                    appDisputed,
                    appSharedCompleted,
                    appSharedNoShow,
                    appSameWorker),
                TARGET));

    assertThat(application(appAllPending)).containsEntry("status", "COMPLETED");
    assertThat(schedules(appAllPending))
        .hasSize(3)
        .allSatisfy(row ->
            assertThat(row)
                .containsEntry("attendance", "ATTENDED")
                .containsEntry("checked_by", "SYSTEM"));
    assertThat(settlements(appAllPending))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("work_days", 3));
    assertThat(application(appNoShowOnly)).containsEntry("status", "NO_SHOW");
    assertThat(settlements(appNoShowOnly)).isEmpty();
    assertThat(application(appDisputed)).containsEntry("status", "ACCEPTED");
    assertThat(schedules(appDisputed))
        .extracting(row -> row.get("attendance") + "/" + row.get("checked_by"))
        .containsExactly("DISPUTED/POSTER", "ATTENDED/SYSTEM");
    assertThat(settlements(appDisputed)).isEmpty();
    assertThat(application(appSharedCompleted)).containsEntry("status", "COMPLETED");
    assertThat(settlements(appSharedCompleted)).hasSize(1);
    assertThat(application(appSharedNoShow)).containsEntry("status", "NO_SHOW");
    assertThat(settlements(appSharedNoShow)).isEmpty();
    assertThat(application(appSameWorker)).containsEntry("status", "COMPLETED");
    assertThat(settlements(appSameWorker)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 공고 잠금을 기다리는 동안 다른 트랜잭션이 지원을 CANCELED로 커밋하면 잠금 뒤 재확인에서 그 건을 실패시키고 근무는 PENDING 그대로이며 정산이 생기지 않는다")
  void cancellationCommittedWhileWaitingForJobLockIsSeenAfterLock() throws Exception {
    long worker = worker();
    long job = job(List.of(DUE_LAST));
    long application = accepted(job, worker);
    WorkScheduleFixture.pending(jdbc, application, worker, DUE_LAST);
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<String> outcome =
          tx.execute(s -> {
            jdbc.queryForObject("SELECT id FROM job_post WHERE id = ? FOR UPDATE", Long.class, job);
            Future<String> started =
                executor.submit(() -> {
                  try {
                    tx.executeWithoutResult(
                        t -> applicationService.autoAttend(List.of(application), TARGET));
                    return "OK";
                  } catch (BusinessException e) {
                    return e.errorCode().name();
                  }
                });
            await().atMost(WAIT).until(() -> started.isDone() || lockWaits() > 0);
            assertThat(started).isNotDone();
            other.update(
                "UPDATE job_application SET status = 'CANCELED', canceled_by = 'APPLICANT'"
                    + " WHERE id = ?",
                application);
            return started;
          });
      assertThat(outcome.get(10, TimeUnit.SECONDS)).isEqualTo("INVALID_STATE");
    }

    assertThat(application(application)).containsEntry("status", "CANCELED");
    assertThat(schedules(application))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("attendance", "PENDING"));
    assertThat(settlements(application)).isEmpty();
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 묶음의 공고 잠금을 기다리는 동안 다른 공고의 마지막 작업일이 뒤로 바뀌면 잠근 뒤 날짜 재확인에서 묶음 전체가 실패하고 아무 근무·지원·정산도 바뀌지 않는다")
  void dateChangeWhileWaitingForJobLockIsRecheckedForWholeBundle() throws Exception {
    long w1 = worker();
    long w2 = worker();
    long lowJob = job(List.of(DUE_LAST));
    long highJob = job(List.of(DUE_LAST));
    long lowApp = accepted(lowJob, w1);
    long highApp = accepted(highJob, w2);
    WorkScheduleFixture.pending(jdbc, lowApp, w1, DUE_LAST);
    WorkScheduleFixture.pending(jdbc, highApp, w2, DUE_LAST);
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<String> outcome =
          tx.execute(s -> {
            jdbc.queryForObject(
                "SELECT id FROM job_post WHERE id = ? FOR UPDATE", Long.class, lowJob);
            Future<String> started =
                executor.submit(() -> {
                  try {
                    tx.executeWithoutResult(
                        t -> applicationService.autoAttend(List.of(lowApp, highApp), TARGET));
                    return "OK";
                  } catch (BusinessException e) {
                    return e.errorCode().name();
                  }
                });
            await().atMost(WAIT).until(() -> started.isDone() || lockWaits() > 0);
            assertThat(started).isNotDone();
            other.update(
                "UPDATE job_post SET last_work_date = ? WHERE id = ?",
                TARGET.minusDays(2),
                highJob);
            return started;
          });
      assertThat(outcome.get(10, TimeUnit.SECONDS)).isEqualTo("INVALID_STATE");
    }

    assertThat(application(lowApp)).containsEntry("status", "ACCEPTED");
    assertThat(application(highApp)).containsEntry("status", "ACCEPTED");
    assertThat(schedules(lowApp))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("attendance", "PENDING"));
    assertThat(schedules(highApp))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("attendance", "PENDING"));
    assertThat(settlements(lowApp)).isEmpty();
    assertThat(settlements(highApp)).isEmpty();
  }

  private long worker() {
    workerSeq++;
    return MemberFixture.insert(
        jdbc, passwordEncoder, "aat-worker" + workerSeq + "@farm.com", "USER", "ACTIVE");
  }

  private long job(List<LocalDate> workDates) {
    return JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, workDates);
  }

  private long accepted(long jobId, long workerId) {
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    return ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
  }

  private Map<String, Object> application(long id) {
    return jdbc.queryForMap("SELECT status, finished_at FROM job_application WHERE id = ?", id);
  }

  private List<Map<String, Object>> schedules(long applicationId) {
    return jdbc.queryForList(
        "SELECT attendance, checked_by FROM work_schedule WHERE application_id = ?"
            + " ORDER BY work_date, id",
        applicationId);
  }

  private List<Map<String, Object>> settlements(long applicationId) {
    return jdbc.queryForList(
        "SELECT id, work_days FROM settlement WHERE application_id = ?", applicationId);
  }

  private int lockWaits() {
    return root.queryForObject(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
  }
}
