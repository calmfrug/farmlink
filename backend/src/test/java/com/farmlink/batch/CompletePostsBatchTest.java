package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.batch.config.DailyJobConfig;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.job.service.JobService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class CompletePostsBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-04-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

  private long poster;
  private int workerSeq;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "cpb-poster@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(spiedJobService());
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'cpb-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-03) 마지막 작업일 = targetDate이고 ACCEPTED 지원이 없는 CLOSED 공고는 배치 실행 뒤 COMPLETED이고 completed_at이 Clock 시각이다")
  void finishedClosedJobIsCompleted() {
    long job = job("CLOSED", List.of(TARGET.minusDays(1), TARGET));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(job)).containsEntry("status", "COMPLETED").containsEntry("completed_at", NOW);
  }

  @Test
  @DisplayName("[BAT-01] (E-03) 마지막 작업일 = targetDate + 1인 CLOSED 공고는 배치 실행 뒤 CLOSED로 남는다")
  void closedJobEndingAfterTargetDateStaysClosed() {
    long finished = job("CLOSED", List.of(TARGET));
    long notYet = job("CLOSED", List.of(TARGET, TARGET.plusDays(1)));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(finished)).containsEntry("status", "COMPLETED");
    assertThat(jobRow(notYet))
        .containsEntry("status", "CLOSED")
        .containsEntry("completed_at", null);
  }

  @Test
  @DisplayName("[BAT-01] (E-03) 수락자 0명으로 배치가 마감한 공고는 마지막 작업일 <= targetDate인 배치 실행 뒤 COMPLETED다")
  void jobClosedByBatchWithoutAcceptedIsCompleted() {
    LocalDate closingDate = TARGET.minusDays(2);
    long job = job("OPEN", List.of(closingDate, TARGET));
    JobExecution closing = runAndWait(closingDate);
    assertThat(closing.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(job)).containsEntry("status", "CLOSED").containsEntry("accepted_count", 0);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(job)).containsEntry("status", "COMPLETED").containsEntry("completed_at", NOW);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-03) 마지막 작업일이 지났고 자동 출근 대상이 아닌 ACCEPTED 지원이 남은 CLOSED 공고는 배치 실행 뒤 CLOSED로 남고 completed_at은 NULL이다")
  void closedJobWithRemainingAcceptedStaysClosed() {
    long finished = job("CLOSED", List.of(TARGET));
    long job = job("CLOSED", List.of(TARGET));
    long application = accepted(job, List.of(TARGET));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(finished)).containsEntry("status", "COMPLETED");
    assertThat(applicationStatus(application)).isEqualTo("ACCEPTED");
    assertThat(jobRow(job)).containsEntry("status", "CLOSED").containsEntry("completed_at", null);
  }

  @Test
  @DisplayName("[BAT-01] (E-03) 지원이 COMPLETED, NO_SHOW, CANCELED뿐인 CLOSED 공고는 배치 실행 뒤 COMPLETED다")
  void closedJobWithOnlyFinishedApplicationsIsCompleted() {
    long job = job("CLOSED", List.of(TARGET.minusDays(1)));
    ApplicationFixture.insert(jdbc, job, worker(), "COMPLETED");
    ApplicationFixture.insert(jdbc, job, worker(), "NO_SHOW");
    ApplicationFixture.insert(jdbc, job, worker(), "CANCELED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(job)).containsEntry("status", "COMPLETED").containsEntry("completed_at", NOW);
  }

  @Test
  @DisplayName(
      "[BAT-01] 마지막 작업일이 지난 OPEN 공고는 CLOSE_RECRUITING이 CLOSED로 바꾼 뒤 ACCEPTED가 없으면 같은 실행에서 COMPLETED가 된다")
  void openJobIsClosedAndCompletedInSameRun() {
    long job = job("OPEN", List.of(TARGET.minusDays(1)));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(job)).containsEntry("status", "COMPLETED").containsEntry("completed_at", NOW);
  }

  @Test
  @DisplayName("[BAT-01] 마지막 작업일이 지난 HIDDEN, CANCELED 공고는 배치 실행 뒤 상태가 바뀌지 않는다")
  void hiddenAndCanceledJobsAreNotCompleted() {
    long finished = job("CLOSED", List.of(TARGET.minusDays(1)));
    long hidden = job("HIDDEN", List.of(TARGET.minusDays(1)));
    long canceled = job("CANCELED", List.of(TARGET.minusDays(1)));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(finished)).containsEntry("status", "COMPLETED");
    assertThat(jobRow(hidden))
        .containsEntry("status", "HIDDEN")
        .containsEntry("completed_at", null);
    assertThat(jobRow(canceled))
        .containsEntry("status", "CANCELED")
        .containsEntry("completed_at", null);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-01) 마지막 작업일 + 3일 = targetDate인 ACCEPTED 지원 하나만 남은 CLOSED 공고는 AUTO_ATTENDANCE가 지원을 COMPLETED로 바꾼 뒤 같은 실행에서 COMPLETED가 된다")
  void autoAttendedJobIsCompletedInSameRun() {
    List<LocalDate> workDates = List.of(TARGET.minusDays(4), TARGET.minusDays(3));
    long job = job("CLOSED", workDates);
    long application = accepted(job, workDates);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(applicationStatus(application)).isEqualTo("COMPLETED");
    assertThat(jobRow(job)).containsEntry("status", "COMPLETED").containsEntry("completed_at", NOW);
  }

  @Test
  @DisplayName("[BAT-01] 한 번 COMPLETED된 targetDate로 다음 날 다시 실행해도 공고 상태와 completed_at이 바뀌지 않는다")
  void rerunAfterCompletedChangesNothing() {
    long job = job("CLOSED", List.of(TARGET));
    JobExecution first = runAndWait(TARGET);
    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(job)).containsEntry("status", "COMPLETED");
    Map<String, Object> before = jobRow(job);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
    assertThat(jobRow(job)).isEqualTo(before).containsEntry("completed_at", NOW);
  }

  @Test
  @DisplayName(
      "[BAT-01] 완료 대상 CLOSED 공고 2건이면 COMPLETE_POSTS의 readCount와 writeCount가 2이고, 다시 실행하면 0이다")
  void completePostsCountsProcessedJobs() {
    job("CLOSED", List.of(TARGET));
    job("CLOSED", List.of(TARGET.minusDays(2)));
    job("CLOSED", List.of(TARGET.plusDays(1)));

    JobExecution first = runAndWait(TARGET);
    JobExecution second = runAndWait(TARGET);

    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(completePostsStep(first.getId()))
        .containsEntry("READ_COUNT", 2L)
        .containsEntry("WRITE_COUNT", 2L);
    assertThat(completePostsStep(second.getId()))
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName(
      "[BAT-01] completeFinished가 예외를 던지면 COMPLETE_POSTS와 Job이 FAILED이고 GRADE부터는 돌며, 정상으로 돌린 뒤 다시 실행하면 COMPLETE_POSTS부터 재시작해 공고가 COMPLETED다")
  void completeFailureFailsJobAndRestartCompletes() {
    long job = job("CLOSED", List.of(TARGET));
    doThrow(new IllegalStateException("E-03 완료 실패"))
        .doCallRealMethod()
        .when(spiedJobService())
        .completeFinished(any(), anyList());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(completePostsStep(failed.getId())).containsEntry("STATUS", "FAILED");
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
            "ATTENDANCE_NOTICE",
            "COMPLETE_POSTS",
            "GRADE",
            "STATS",
            "RESTORE_BLINDED",
            "REMIND_WORK",
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
    assertThat(jobRow(job)).containsEntry("status", "CLOSED");

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId()))
        .containsExactly("COMPLETE_POSTS", "RETRY_EXPIRE_APPLICATIONS");
    assertThat(jobRow(job)).containsEntry("status", "COMPLETED").containsEntry("completed_at", NOW);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-03) COMPLETE_POSTS 둘째 묶음에서 예외가 나면 첫 묶음 공고는 COMPLETED로 남고 completed_at이 그대로이며 둘째 묶음 공고는 CLOSED이고 다시 실행하면 남은 건만 처리한다")
  void completePostsChunkFailureRollsBackOnlySecondChunkAndRestartProcessesRemaining() {
    int chunkSize = DailyJobConfig.COMPLETE_POSTS_CHUNK_SIZE;
    List<Long> jobIds = new ArrayList<>();
    for (int i = 0; i < chunkSize + 1; i++) {
      jobIds.add(job("CLOSED", List.of(TARGET)));
    }
    long failingJobId = jobIds.get(chunkSize);
    AtomicBoolean failed = new AtomicBoolean();
    doAnswer(
            invocation -> {
              List<Long> ids = invocation.getArgument(1);
              if (ids.contains(failingJobId) && failed.compareAndSet(false, true)) {
                throw new IllegalStateException("둘째 묶음 완료 실패");
              }
              return invocation.callRealMethod();
            })
        .when(spiedJobService())
        .completeFinished(any(), anyList());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(completePostsStep(execution.getId())).containsEntry("STATUS", "FAILED");
    for (int i = 0; i < chunkSize; i++) {
      assertThat(jobRow(jobIds.get(i)))
          .containsEntry("status", "COMPLETED")
          .containsEntry("completed_at", NOW);
    }
    assertThat(jobRow(failingJobId))
        .containsEntry("status", "CLOSED")
        .containsEntry("completed_at", null);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobRow(jobIds.get(0)))
        .containsEntry("status", "COMPLETED")
        .containsEntry("completed_at", NOW);
    assertThat(jobRow(failingJobId))
        .containsEntry("status", "COMPLETED")
        .containsEntry("completed_at", LocalDateTime.of(2031, 4, 2, 12, 0));
    assertThat(completePostsStep(restarted.getId()))
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-03) COMPLETE_POSTS 묶음마다 커밋해 둘째 묶음이 잠금을 기다리는 동안 첫 묶음 공고를 다른 연결이 NOWAIT로 잠글 수 있고 처리 건수 합은 공고 수와 같다")
  void completePostsCommitsEachChunk() throws Exception {
    int chunkSize = DailyJobConfig.COMPLETE_POSTS_CHUNK_SIZE;
    List<Long> jobIds = new ArrayList<>();
    for (int i = 0; i < chunkSize + 1; i++) {
      jobIds.add(job("CLOSED", List.of(TARGET)));
    }
    long firstChunkJob = jobIds.get(0);
    long blockedJob = jobIds.get(chunkSize);
    JdbcTemplate other =
        new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), dbUsername(), dbPassword()));
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<?> holder =
          executor.submit(() -> {
            tx.executeWithoutResult(status -> {
              jdbc.queryForObject(
                  "SELECT id FROM job_post WHERE id = ? FOR UPDATE", Long.class, blockedJob);
              locked.countDown();
              try {
                release.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            });
            return null;
          });
      try {
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        BatchExecutionItem item = launcher.run(TARGET);
        await()
            .atMost(Duration.ofSeconds(10))
            .until(() ->
                "COMPLETED"
                    .equals(
                        other.queryForObject(
                            "SELECT status FROM job_post WHERE id = ?",
                            String.class,
                            firstChunkJob)));
        assertThat(
                other.queryForObject(
                    "SELECT id FROM job_post WHERE id = ? FOR UPDATE NOWAIT",
                    Long.class,
                    firstChunkJob))
            .isEqualTo(firstChunkJob);
        release.countDown();
        holder.get(10, TimeUnit.SECONDS);
        BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
        JobExecution execution = jobRepository.getJobExecution(item.id());
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jobIds)
            .allSatisfy(id -> assertThat(jobRow(id)).containsEntry("status", "COMPLETED"));
        assertThat(completePostsStep(execution.getId()))
            .containsEntry("READ_COUNT", (long) chunkSize + 1)
            .containsEntry("WRITE_COUNT", (long) chunkSize + 1);
      } finally {
        release.countDown();
        holder.get(10, TimeUnit.SECONDS);
      }
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-03) ACCEPTED 지원이 남은 CLOSED 공고가 다른 트랜잭션에 잠겨 있어도 COMPLETE_POSTS는 기다리지 않고 끝난다")
  void completePostsDoesNotLockJobWithAcceptedApplication() throws Exception {
    long job = job("CLOSED", List.of(TARGET));
    accepted(job, List.of(TARGET));
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<?> holder =
          executor.submit(() -> {
            tx.executeWithoutResult(status -> {
              jdbc.queryForObject(
                  "SELECT id FROM job_post WHERE id = ? FOR UPDATE", Long.class, job);
              locked.countDown();
              try {
                release.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            });
            return null;
          });
      assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
      try {
        JobExecution execution = runAndWait(TARGET);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jobRow(job))
            .containsEntry("status", "CLOSED")
            .containsEntry("completed_at", null);
      } finally {
        release.countDown();
        holder.get(10, TimeUnit.SECONDS);
      }
    }
  }

  private JobService spiedJobService() {
    return AopTestUtils.getUltimateTargetObject(jobService);
  }

  private long job(String status, List<LocalDate> workDates) {
    return JobFixture.insert(jdbc, poster, status, CREATED_AT, workDates);
  }

  private long worker() {
    workerSeq++;
    return MemberFixture.insert(
        jdbc, passwordEncoder, "cpb-worker" + workerSeq + "@farm.com", "USER", "ACTIVE");
  }

  private long accepted(long job, List<LocalDate> workDates) {
    long worker = worker();
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", job);
    long application = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    for (LocalDate date : workDates) {
      WorkScheduleFixture.pending(jdbc, application, worker, date);
    }
    return application;
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private Map<String, Object> jobRow(long id) {
    return jdbc.queryForMap(
        "SELECT status, (SELECT MAX(accepted_count) FROM job_post_date d WHERE d.job_post_id ="
            + " job_post.id) AS accepted_count, completed_at, updated_at FROM job_post WHERE id = ?",
        id);
  }

  private String applicationStatus(long id) {
    return jdbc.queryForObject("SELECT status FROM job_application WHERE id = ?", String.class, id);
  }

  private Map<String, Object> completePostsStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'COMPLETE_POSTS'",
        executionId);
  }
}
