package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;

class WorkReminderBatchTest extends SpyBeansIntegrationTestBase {

  private static final Instant FIXED = Instant.parse("2031-03-31T15:10:00Z");
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 2);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED).when(clock).instant();
  }

  @AfterEach
  void tearDown() {
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    Mockito.reset(spiedNotificationService());
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'wrb-%@farm.com'");
  }

  @Test
  @DisplayName("[BAT-01] 일 배치 Job을 실행해 끝나면 Step 목록에 REMIND_WORK가 있고 상태 COMPLETED이며 처리 건수가 만든 알림 수다")
  void remindWorkStepRunsAndCountsCreatedNotifications() {
    long poster =
        MemberFixture.insert(jdbc, passwordEncoder, "wrb-poster@farm.com", "USER", "ACTIVE");
    long worker =
        MemberFixture.insert(jdbc, passwordEncoder, "wrb-worker@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");

    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .contains("REMIND_WORK", "COLLECT_WEATHER");
    assertThat(remindWorkStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WORK_REMINDER' AND member_id = ?",
                Integer.class,
                worker))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[NOT-06] 대상 조회 뒤 다른 실행이 같은 키를 먼저 넣어도 notifyEach는 중복 키를 만나면 이미 있는 키를 빼고 다시 넣으며 다시 실행해도 중복이 없다 (ADR-109)")
  void duplicateKeyBetweenTargetsAndWriteSkipsExistingAndCreatesRemaining() throws Exception {
    long poster =
        MemberFixture.insert(jdbc, passwordEncoder, "wrb-poster@farm.com", "USER", "ACTIVE");
    long worker1 =
        MemberFixture.insert(jdbc, passwordEncoder, "wrb-worker1@farm.com", "USER", "ACTIVE");
    long worker2 =
        MemberFixture.insert(jdbc, passwordEncoder, "wrb-worker2@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(WORK_DATE));
    long firstApplication = ApplicationFixture.insert(jdbc, job, worker1, "ACCEPTED");
    long secondApplication = ApplicationFixture.insert(jdbc, job, worker2, "ACCEPTED");
    String firstKey = "WORK_REMINDER:" + firstApplication + ":" + WORK_DATE;
    AtomicBoolean firstCall = new AtomicBoolean(true);
    doAnswer(
            invocation -> {
              if (firstCall.compareAndSet(true, false)) {
                runInOtherThread(() ->
                    jdbc.update(
                        "INSERT INTO notification (member_id, type, message, job_post_id,"
                            + " application_id, dedupe_key, created_at)"
                            + " VALUES (?, 'WORK_REMINDER', '먼저 넣은 알림', ?, ?, ?, ?)",
                        worker1,
                        job,
                        firstApplication,
                        firstKey,
                        LocalDateTime.of(2031, 4, 1, 0, 10)));
              }
              return invocation.callRealMethod();
            })
        .when(spiedNotificationService())
        .notifyEach(eq(NotificationType.WORK_REMINDER), any());

    JobExecution first = runAndWait(TARGET);

    assertThat(remindWorkStep(first.getId())).containsEntry("STATUS", "COMPLETED");
    assertThat(
            jdbc.queryForList(
                "SELECT member_id FROM notification WHERE type = 'WORK_REMINDER' ORDER BY id",
                Long.class))
        .containsExactly(worker1, worker2);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE dedupe_key = ?", Integer.class, firstKey))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForList(
                "SELECT n.member_id FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.type = 'WORK_REMINDER'",
                Long.class))
        .containsExactly(worker2);

    JobExecution second = runAndWait(TARGET);

    assertThat(remindWorkStep(second.getId())).containsEntry("STATUS", "COMPLETED");
    assertThat(notificationCount(worker1)).isEqualTo(1);
    assertThat(notificationCount(worker2)).isEqualTo(1);
    assertThat(
            jdbc.queryForList(
                "SELECT n.member_id FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.type = 'WORK_REMINDER'",
                Long.class))
        .containsExactly(worker2);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.type = 'WORK_REMINDER' AND n.application_id = ?",
                Integer.class,
                secondApplication))
        .isEqualTo(1);
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return jobRepository.getJobExecution(item.id());
  }

  private int notificationCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE type = 'WORK_REMINDER' AND member_id = ?",
        Integer.class,
        memberId);
  }

  private Map<String, Object> remindWorkStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'REMIND_WORK'",
        executionId);
  }

  private NotificationService spiedNotificationService() {
    return AopTestUtils.getUltimateTargetObject(notificationService);
  }

  private static void runInOtherThread(Runnable action) throws Exception {
    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      executor.submit(action).get(30, TimeUnit.SECONDS);
    }
  }
}
