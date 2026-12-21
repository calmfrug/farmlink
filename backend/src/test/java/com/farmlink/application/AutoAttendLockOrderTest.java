package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class AutoAttendLockOrderTest extends IntegrationTestBase {

  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate DUE = LocalDate.of(2031, 3, 28);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final Duration WAIT = Duration.ofSeconds(10);

  @Autowired ApplicationService applicationService;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private final JdbcTemplate other =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), dbUsername(), dbPassword()));
  private final JdbcTemplate root =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'aalo-%@farm.com'");
  }

  @Test
  @DisplayName("[BAT-01] 자동 출근이 지원 id 순서와 반대인 두 공고 중 낮은 id의 공고 잠금을 기다리는 동안 높은 id의 공고는 아직 잠그지 않았다")
  void jobsAreLockedInAscendingIdOrder() throws Exception {
    long poster = member("aalo-poster@farm.com");
    long w1 = member("aalo-w1@farm.com");
    long w2 = member("aalo-w2@farm.com");
    long lowJob = job(poster, List.of(DUE));
    long highJob = job(poster, List.of(DUE));
    long appToHigh = accepted(highJob, w1);
    long appToLow = accepted(lowJob, w2);
    assertThat(appToHigh).isLessThan(appToLow);
    assertThat(lowJob).isLessThan(highJob);

    runWhileHeld(
        "job_post",
        lowJob,
        () -> assertUnlocked("job_post", highJob),
        List.of(appToLow, appToHigh));

    assertThat(status("job_application", appToLow)).isEqualTo("COMPLETED");
    assertThat(status("job_application", appToHigh)).isEqualTo("COMPLETED");
  }

  @Test
  @DisplayName("[BAT-01] 자동 출근이 낮은 id의 회원 잠금을 기다리는 동안 높은 id의 회원과 지원은 아직 잠그지 않았다")
  void membersAreLockedInAscendingIdOrderBeforeApplications() throws Exception {
    long poster = member("aalo-poster@farm.com");
    long w1 = member("aalo-w1@farm.com");
    long w2 = member("aalo-w2@farm.com");
    long job = job(poster, List.of(DUE));
    long app1 = accepted(job, w1);
    long app2 = accepted(job, w2);
    assertThat(poster).isLessThan(w1);

    runWhileHeld(
        "member",
        poster,
        () -> {
          assertUnlocked("member", w1);
          assertUnlocked("job_application", app1);
          assertUnlocked("job_application", app2);
        },
        List.of(app1, app2));

    assertThat(status("job_application", app1)).isEqualTo("COMPLETED");
    assertThat(status("job_application", app2)).isEqualTo("COMPLETED");
  }

  @Test
  @DisplayName("[BAT-01] 자동 출근이 낮은 id의 지원 잠금을 기다리는 동안 높은 id의 지원과 근무는 아직 잠그지 않았다")
  void applicationsAreLockedInAscendingIdOrderBeforeSchedules() throws Exception {
    long poster = member("aalo-poster@farm.com");
    long w1 = member("aalo-w1@farm.com");
    long w2 = member("aalo-w2@farm.com");
    long job = job(poster, List.of(DUE));
    long app1 = accepted(job, w1);
    long app2 = accepted(job, w2);
    long schedule1 = WorkScheduleFixture.idOf(jdbc, app1, DUE);
    long schedule2 = WorkScheduleFixture.idOf(jdbc, app2, DUE);
    assertThat(app1).isLessThan(app2);

    runWhileHeld(
        "job_application",
        app1,
        () -> {
          assertUnlocked("job_application", app2);
          assertUnlocked("work_schedule", schedule1);
          assertUnlocked("work_schedule", schedule2);
        },
        List.of(app1, app2));

    assertThat(status("job_application", app1)).isEqualTo("COMPLETED");
    assertThat(status("job_application", app2)).isEqualTo("COMPLETED");
  }

  @Test
  @DisplayName("[BAT-01] 자동 출근이 낮은 id의 근무 잠금을 기다리는 동안 높은 id의 근무는 아직 잠그지 않았다")
  void schedulesAreLockedInAscendingIdOrder() throws Exception {
    long poster = member("aalo-poster@farm.com");
    long w1 = member("aalo-w1@farm.com");
    long w2 = member("aalo-w2@farm.com");
    long job = job(poster, List.of(DUE));
    long app1 = accepted(job, w1);
    long app2 = accepted(job, w2);
    long schedule1 = WorkScheduleFixture.idOf(jdbc, app1, DUE);
    long schedule2 = WorkScheduleFixture.idOf(jdbc, app2, DUE);
    assertThat(schedule1).isLessThan(schedule2);

    runWhileHeld(
        "work_schedule",
        schedule1,
        () -> assertUnlocked("work_schedule", schedule2),
        List.of(app1, app2));

    assertThat(status("job_application", app1)).isEqualTo("COMPLETED");
    assertThat(status("job_application", app2)).isEqualTo("COMPLETED");
  }

  private void runWhileHeld(
      String heldTable, long heldId, Runnable assertions, List<Long> applicationIds)
      throws Exception {
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<?> batch =
          tx.execute(s -> {
            jdbc.queryForObject(
                "SELECT id FROM " + heldTable + " WHERE id = ? FOR UPDATE", Long.class, heldId);
            Future<?> started =
                executor.submit(() ->
                    tx.executeWithoutResult(
                        t -> applicationService.autoAttend(applicationIds, TARGET)));
            await().atMost(WAIT).until(() -> started.isDone() || lockWaits() > 0);
            assertThat(started).isNotDone();
            assertions.run();
            return started;
          });
      batch.get(10, TimeUnit.SECONDS);
    }
  }

  private void assertUnlocked(String table, long id) {
    assertThat(
            other.queryForObject(
                "SELECT id FROM " + table + " WHERE id = ? FOR UPDATE NOWAIT", Long.class, id))
        .isEqualTo(id);
  }

  private int lockWaits() {
    return root.queryForObject(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
  }

  private long job(long poster, List<LocalDate> workDates) {
    return JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, workDates);
  }

  private long accepted(long jobId, long workerId) {
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", jobId);
    long application = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, application, workerId, DUE);
    return application;
  }

  private String status(String table, long id) {
    return jdbc.queryForObject("SELECT status FROM " + table + " WHERE id = ?", String.class, id);
  }
}
