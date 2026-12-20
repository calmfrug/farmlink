package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.config.DailyJobConfig;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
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

class CloseRecruitingBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-04-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate LAST_WORK_DATE = TARGET.plusDays(2);
  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;

  private long poster;
  private long worker;
  private long otherWorker;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "crb-poster@farm.com", "USER", "ACTIVE");
    worker = MemberFixture.insert(jdbc, passwordEncoder, "crb-worker@farm.com", "USER", "ACTIVE");
    otherWorker =
        MemberFixture.insert(jdbc, passwordEncoder, "crb-other@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(spiedApplicationService());
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_offer");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'crb-%@farm.com'");
  }

  @Test
  @DisplayName("[BAT-01] 첫 작업일 = targetDate인 OPEN 공고는 배치 실행 뒤 CLOSED다")
  void openOnTargetDateIsClosed() {
    long job = job("OPEN", TARGET);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobStatus(job)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("[RPT-08] 가려진 OPEN 공고의 첫 작업일이 targetDate 이하이면 배치 실행 뒤 CLOSED가 되고 blinded_at은 그대로다")
  void blindedOpenIsClosedKeepingBlindedAt() {
    long job = job("OPEN", TARGET);
    jdbc.update("UPDATE job_post SET blinded_at = '2031-03-30 10:00:00' WHERE id = ?", job);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobStatus(job)).isEqualTo("CLOSED");
    assertThat(
            jdbc.queryForObject(
                "SELECT blinded_at FROM job_post WHERE id = ?", LocalDateTime.class, job))
        .isEqualTo(LocalDateTime.of(2031, 3, 30, 10, 0, 0));
  }

  @Test
  @DisplayName("[BAT-01] 첫 작업일 = targetDate + 1인 OPEN 공고는 배치 실행 뒤 OPEN으로 남는다")
  void openAfterTargetDateStaysOpen() {
    long closing = job("OPEN", TARGET);
    long notYet = job("OPEN", TARGET.plusDays(1));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobStatus(closing)).isEqualTo("CLOSED");
    assertThat(jobStatus(notYet)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[BAT-01] 첫 작업일이 targetDate보다 앞인 OPEN 공고는 배치 실행 뒤 CLOSED다")
  void openBeforeTargetDateIsClosed() {
    long job = job("OPEN", TARGET.minusDays(3));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobStatus(job)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("[BAT-01] V20으로 OPEN이 된 옛 PENDING 공고(첫 작업일이 지남)는 일 배치 뒤 CLOSED가 된다")
  void legacyPendingConvertedToOpenIsClosed() {
    long migrated = job("OPEN", TARGET.minusDays(5));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobStatus(migrated)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName("[BAT-01] 첫 작업일이 지난 HIDDEN, CANCELED, COMPLETED 공고는 배치 실행 뒤 상태가 바뀌지 않는다")
  void otherStatusesAreNotClosed() {
    long closing = job("OPEN", TARGET.minusDays(1));
    long hidden = job("HIDDEN", TARGET.minusDays(1));
    long canceled = job("CANCELED", TARGET.minusDays(1));
    long completed = job("COMPLETED", TARGET.minusDays(1));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobStatus(closing)).isEqualTo("CLOSED");
    assertThat(jobStatus(hidden)).isEqualTo("HIDDEN");
    assertThat(jobStatus(canceled)).isEqualTo("CANCELED");
    assertThat(jobStatus(completed)).isEqualTo("COMPLETED");
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) 첫 작업일이 지난 OPEN 공고의 APPLIED 지원은 배치 실행 뒤 CANCELED(canceled_by SYSTEM, canceled_at 기록, cancel_reason NULL)이고 ACCEPTED 지원은 그대로다")
  void appliedOfStartedOpenJobIsCanceledBySystem() {
    long job = job("OPEN", TARGET);
    long applied = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");
    long accepted = ApplicationFixture.insert(jdbc, job, otherWorker, "ACCEPTED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(applied))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM")
        .containsEntry("canceled_at", CANCELED_AT)
        .containsEntry("cancel_reason", null);
    assertThat(application(accepted))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("canceled_by", null)
        .containsEntry("canceled_at", null);
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 첫 작업일이 지난 공고의 APPLIED 지원을 모집 마감 배치가 SYSTEM 취소해도 알림이 생기지 않는다")
  void systemCancelCreatesNoNotification() {
    long job = job("OPEN", TARGET);
    ApplicationFixture.insert(jdbc, job, worker, "APPLIED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id IN (?, ?)",
                Integer.class,
                poster,
                worker))
        .isZero();
  }

  @Test
  @DisplayName("[BAT-01] (E-14) 정원이 차서 이미 CLOSED이고 첫 작업일이 지난 공고의 APPLIED 지원도 배치 실행 뒤 SYSTEM 취소된다")
  void appliedOfStartedClosedJobIsCanceledBySystem() {
    long job = job("CLOSED", TARGET.minusDays(1));
    JobFixture.fill(jdbc, job);
    long applied = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(applied))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM")
        .containsEntry("canceled_at", CANCELED_AT);
  }

  @Test
  @DisplayName("[BAT-01] (E-14) 첫 작업일 = targetDate + 1인 공고의 APPLIED 지원은 배치 실행 뒤 APPLIED로 남는다")
  void appliedOfNotStartedJobStaysApplied() {
    long started = job("OPEN", TARGET);
    long canceled = ApplicationFixture.insert(jdbc, started, worker, "APPLIED");
    long notStarted = job("OPEN", TARGET.plusDays(1));
    long remaining =
        ApplicationFixture.insert(jdbc, notStarted, worker, "APPLIED", TARGET.atStartOfDay());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(canceled)).containsEntry("status", "CANCELED");
    assertThat(application(remaining))
        .containsEntry("status", "APPLIED")
        .containsEntry("canceled_by", null);
  }

  @Test
  @DisplayName("[BAT-01] (E-14) 마감된 공고의 accepted_count는 배치 실행 전과 같다")
  void closingKeepsAcceptedCount() {
    long job = job("OPEN", TARGET);
    jdbc.update("UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ?", job);
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    ApplicationFixture.insert(jdbc, job, otherWorker, "ACCEPTED");
    long applied =
        ApplicationFixture.insert(
            jdbc,
            job,
            MemberFixture.insert(jdbc, passwordEncoder, "crb-third@farm.com", "USER", "ACTIVE"),
            "APPLIED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobStatus(job)).isEqualTo("CLOSED");
    assertThat(application(applied)).containsEntry("status", "CANCELED");
    assertThat(acceptedCount(job)).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "[BAT-01] cancelAppliedOfStartedJobs가 예외를 던지면 마감 대상 공고가 OPEN으로 남고(롤백) CLOSE_RECRUITING과 Job이 FAILED이며 AUTO_ATTENDANCE Step 실행이 없다")
  void cancelFailureRollsBackClosing() {
    long job = job("OPEN", TARGET);
    long applied = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");
    doThrow(new IllegalStateException("E-14 취소 실패"))
        .when(spiedApplicationService())
        .cancelAppliedOfStartedJobs(any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "GRADE",
            "STATS",
            "RESTORE_BLINDED",
            "REMIND_WORK",
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN");
    assertThat(stepStatus(execution.getId(), "CLOSE_RECRUITING")).isEqualTo("FAILED");
    assertThat(jobStatus(job)).isEqualTo("OPEN");
    assertThat(application(applied)).containsEntry("status", "APPLIED");
  }

  @Test
  @DisplayName(
      "[BAT-01] cancelAppliedOfStartedJobs 실패 뒤 테스트 빈을 정상으로 돌리고 같은 targetDate로 다시 실행하면 재시작으로 공고가 CLOSED, APPLIED가 SYSTEM 취소되고 Job이 COMPLETED다")
  void restartAfterCancelFailureCompletes() {
    long job = job("OPEN", TARGET);
    long applied = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");
    doThrow(new IllegalStateException("E-14 취소 실패"))
        .doCallRealMethod()
        .when(spiedApplicationService())
        .cancelAppliedOfStartedJobs(any());
    JobExecution failed = runAndWait(TARGET);
    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(jobStatus(job)).isEqualTo("OPEN");

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
            "ATTENDANCE_NOTICE",
            "COMPLETE_POSTS");
    assertThat(jobStatus(job)).isEqualTo("CLOSED");
    assertThat(application(applied))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM")
        .containsEntry("canceled_at", CANCELED_AT);
  }

  @Test
  @DisplayName("[BAT-01] 한 번 COMPLETED된 targetDate로 다음 날 다시 실행해도 공고·지원 상태와 canceled_at이 바뀌지 않는다")
  void rerunAfterCompletedChangesNothing() {
    long job = job("OPEN", TARGET);
    long applied = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");
    long accepted = ApplicationFixture.insert(jdbc, job, otherWorker, "ACCEPTED");
    JobExecution first = runAndWait(TARGET);
    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    Map<String, Object> jobBefore = jobRow(job);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
    assertThat(jobRow(job)).isEqualTo(jobBefore);
    assertThat(jobStatus(job)).isEqualTo("CLOSED");
    assertThat(application(applied))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_at", CANCELED_AT);
    assertThat(application(accepted)).containsEntry("status", "ACCEPTED");
  }

  @Test
  @DisplayName(
      "[BAT-01] 마감할 OPEN 공고 2건과 SYSTEM 취소할 APPLIED 지원 3건이면 CLOSE_RECRUITING의 readCount와 writeCount가 모두 5다")
  void closeRecruitingCountsBoth() {
    long first = job("OPEN", TARGET);
    long second = job("OPEN", TARGET.minusDays(2));
    long alreadyClosed = job("CLOSED", TARGET.minusDays(1));
    ApplicationFixture.insert(jdbc, first, worker, "APPLIED");
    ApplicationFixture.insert(jdbc, second, otherWorker, "APPLIED");
    ApplicationFixture.insert(jdbc, alreadyClosed, worker, "APPLIED");
    ApplicationFixture.insert(jdbc, alreadyClosed, otherWorker, "ACCEPTED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForMap(
                "SELECT READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
                    + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'CLOSE_RECRUITING'",
                execution.getId()))
        .containsEntry("READ_COUNT", 5L)
        .containsEntry("WRITE_COUNT", 5L);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) 첫 작업일이 지난 HIDDEN 공고는 cancelAppliedOfStartedJobs의 대상 공고 id 목록에 들지 않는다")
  void hiddenJobsAreNotTargets() {
    long open = job("OPEN", TARGET);
    long closed = job("CLOSED", TARGET.minusDays(1));
    long hidden = job("HIDDEN", TARGET.minusDays(1));
    long canceled = ApplicationFixture.insert(jdbc, open, worker, "APPLIED");
    long hiddenApplied = ApplicationFixture.insert(jdbc, hidden, worker, "APPLIED");
    List<List<Long>> targetJobIds = new ArrayList<>();
    doAnswer(
            invocation -> {
              @SuppressWarnings("unchecked")
              List<Long> ids =
                  (List<Long>)
                      Mockito.mockingDetails(jobMapper)
                          .getMockCreationSettings()
                          .getDefaultAnswer()
                          .answer(invocation);
              targetJobIds.add(ids);
              return ids;
            })
        .when(jobMapper)
        .findStartedRecruitingIds(any());

    List<Long> ids =
        new TransactionTemplate(transactionManager)
            .execute(s -> jobService.idsOfStartedRecruiting(TARGET));
    int count =
        new TransactionTemplate(transactionManager)
            .execute(s -> applicationService.cancelAppliedOfStartedJobs(ids));

    assertThat(count).isEqualTo(1);
    assertThat(targetJobIds).hasSize(1);
    assertThat(targetJobIds.get(0)).containsExactlyInAnyOrder(open, closed);
    assertThat(targetJobIds.get(0)).doesNotContain(hidden);
    assertThat(application(canceled))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_at", CANCELED_AT);
    assertThat(application(hiddenApplied)).containsEntry("status", "APPLIED");
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) (E-26) CLOSE_RECRUITING 둘째 묶음에서 예외가 나면 첫 묶음 공고는 CLOSED이고 APPLIED·OFFERED가 0건이며 둘째 묶음 공고는 OPEN이고 APPLIED·OFFERED가 그대로이고 EXPIRE_APPLICATIONS는 실행되지 않는다")
  void closeRecruitingChunkFailureRollsBackOnlySecondChunk() {
    int chunkSize = DailyJobConfig.CLOSE_RECRUITING_CHUNK_SIZE;
    long seekerPost = seekerPost();
    List<Long> jobIds = new ArrayList<>();
    List<Long> appliedIds = new ArrayList<>();
    List<Long> offeredJobIds = new ArrayList<>();
    List<Long> offerIds = new ArrayList<>();
    for (int i = 0; i < chunkSize + 1; i++) {
      long jobId = job("OPEN", TARGET);
      jobIds.add(jobId);
      appliedIds.add(ApplicationFixture.insert(jdbc, jobId, worker, "APPLIED"));
      if (i % 2 == 0) {
        offeredJobIds.add(jobId);
        offerIds.add(JobOfferFixture.insert(jdbc, jobId, seekerPost, poster, worker, "OFFERED"));
      }
    }
    long failingJobId = jobIds.get(chunkSize);
    failCancelForJob(failingJobId);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(stepStatus(execution.getId(), "CLOSE_RECRUITING")).isEqualTo("FAILED");
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .doesNotContain("EXPIRE_APPLICATIONS");
    for (int i = 0; i < chunkSize; i++) {
      assertThat(jobStatus(jobIds.get(i))).isEqualTo("CLOSED");
      assertThat(application(appliedIds.get(i)))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
    }
    for (int i = 0; i < offerIds.size(); i++) {
      if (offeredJobIds.get(i).equals(failingJobId)) {
        assertThat(offerRow(offerIds.get(i))).containsEntry("status", "OFFERED");
      } else {
        assertThat(offerRow(offerIds.get(i)))
            .containsEntry("status", "CANCELED")
            .containsEntry("canceled_by", "SYSTEM");
      }
    }
    assertThat(jobStatus(failingJobId)).isEqualTo("OPEN");
    assertThat(application(appliedIds.get(chunkSize))).containsEntry("status", "APPLIED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status ="
                    + " 'APPLIED'",
                Integer.class,
                jobIds.get(0)))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer WHERE job_post_id = ? AND status = 'OFFERED'",
                Integer.class,
                jobIds.get(0)))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status ="
                    + " 'APPLIED'",
                Integer.class,
                failingJobId))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer WHERE job_post_id = ? AND status = 'OFFERED'",
                Integer.class,
                failingJobId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) (E-26) CLOSE_RECRUITING 실패 뒤 같은 targetDate로 다시 실행하면 남은 묶음만 처리해 첫 묶음 지원의 canceled_at은 그대로이고 모두 CLOSED이며 APPLICATION_EXPIRED 알림은 0건이다")
  void closeRecruitingChunkFailureRestartProcessesRemaining() {
    int chunkSize = DailyJobConfig.CLOSE_RECRUITING_CHUNK_SIZE;
    long seekerPost = seekerPost();
    List<Long> jobIds = new ArrayList<>();
    List<Long> appliedIds = new ArrayList<>();
    List<Long> offerIds = new ArrayList<>();
    for (int i = 0; i < chunkSize + 1; i++) {
      long jobId = job("OPEN", TARGET);
      jobIds.add(jobId);
      appliedIds.add(ApplicationFixture.insert(jdbc, jobId, worker, "APPLIED"));
      if (i % 2 == 0) {
        offerIds.add(JobOfferFixture.insert(jdbc, jobId, seekerPost, poster, worker, "OFFERED"));
      }
    }
    long failingJobId = jobIds.get(chunkSize);
    failCancelForJob(failingJobId);
    JobExecution failed = runAndWait(TARGET);
    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobIds).allSatisfy(id -> assertThat(jobStatus(id)).isEqualTo("CLOSED"));
    assertThat(appliedIds)
        .allSatisfy(id ->
            assertThat(application(id))
                .containsEntry("status", "CANCELED")
                .containsEntry("canceled_by", "SYSTEM"));
    assertThat(application(appliedIds.get(0))).containsEntry("canceled_at", CANCELED_AT);
    assertThat(offerIds)
        .allSatisfy(id ->
            assertThat(offerRow(id))
                .containsEntry("status", "CANCELED")
                .containsEntry("canceled_by", "SYSTEM"));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'APPLICATION_EXPIRED'",
                Integer.class))
        .isZero();
    Map<String, Object> closeStep =
        jdbc.queryForMap(
            "SELECT READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
                + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'CLOSE_RECRUITING'",
            restarted.getId());
    assertThat(closeStep).containsEntry("READ_COUNT", 3L).containsEntry("WRITE_COUNT", 3L);
  }

  @Test
  @DisplayName(
      "[BAT-01] CLOSE_RECRUITING 묶음마다 커밋해 둘째 묶음이 잠금을 기다리는 동안 첫 묶음 공고를 다른 연결이 NOWAIT로 잠글 수 있고 처리 건수 합은 공고 수와 같다")
  void closeRecruitingCommitsEachChunk() throws Exception {
    int chunkSize = DailyJobConfig.CLOSE_RECRUITING_CHUNK_SIZE;
    List<Long> jobIds = new ArrayList<>();
    for (int i = 0; i < chunkSize + 1; i++) {
      jobIds.add(job("OPEN", TARGET));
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
                "CLOSED"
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
        assertThat(jobIds).allSatisfy(id -> assertThat(jobStatus(id)).isEqualTo("CLOSED"));
        assertThat(
                jdbc.queryForMap(
                    "SELECT READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
                        + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'CLOSE_RECRUITING'",
                    execution.getId()))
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
      "[BAT-01] (E-14) (E-26) 대상 목록을 읽은 뒤 작업일이 targetDate 뒤로 바뀐 OPEN 공고와 HIDDEN 공고는 지원·제안을 취소하지 않고 그대로인 공고만 마감·취소한다")
  void closeRecruitingChunkRecheckSkipsChangedJobs() {
    long seekerPost = seekerPost();
    long changedDates = job("OPEN", TARGET);
    long hidden = job("OPEN", TARGET);
    long unchanged = job("OPEN", TARGET);
    long changedDatesApplied = ApplicationFixture.insert(jdbc, changedDates, worker, "APPLIED");
    long hiddenApplied = ApplicationFixture.insert(jdbc, hidden, worker, "APPLIED");
    long unchangedApplied = ApplicationFixture.insert(jdbc, unchanged, worker, "APPLIED");
    long changedDatesOffer =
        JobOfferFixture.insert(jdbc, changedDates, seekerPost, poster, worker, "OFFERED");
    long hiddenOffer = JobOfferFixture.insert(jdbc, hidden, seekerPost, poster, worker, "OFFERED");
    long unchangedOffer =
        JobOfferFixture.insert(jdbc, unchanged, seekerPost, poster, worker, "OFFERED");

    List<Long> targets = dailyBatchTasks.closeRecruitingTargets(TARGET);
    assertThat(targets).containsExactly(changedDates, hidden, unchanged);
    jdbc.update(
        "UPDATE job_post SET status = 'OPEN', first_work_date = DATE_ADD(first_work_date,"
            + " INTERVAL 1 DAY), last_work_date = DATE_ADD(last_work_date, INTERVAL 1 DAY)"
            + " WHERE id = ?",
        changedDates);
    jdbc.update(
        "UPDATE job_post_date SET work_date = DATE_ADD(work_date, INTERVAL 1 DAY)"
            + " WHERE job_post_id = ?",
        changedDates);
    jdbc.update(
        "UPDATE job_post SET status = 'HIDDEN', hidden_reason = '테스트' WHERE id = ?", hidden);

    long count =
        new TransactionTemplate(transactionManager)
            .execute(s -> dailyBatchTasks.closeRecruiting(TARGET, targets));

    assertThat(jobStatus(changedDates)).isEqualTo("OPEN");
    assertThat(application(changedDatesApplied)).containsEntry("status", "APPLIED");
    assertThat(offerRow(changedDatesOffer)).containsEntry("status", "OFFERED");
    assertThat(jobStatus(hidden)).isEqualTo("HIDDEN");
    assertThat(application(hiddenApplied)).containsEntry("status", "APPLIED");
    assertThat(offerRow(hiddenOffer)).containsEntry("status", "OFFERED");
    assertThat(jobStatus(unchanged)).isEqualTo("CLOSED");
    assertThat(application(unchangedApplied))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(offerRow(unchangedOffer))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(count).isEqualTo(3);
  }

  private void failCancelForJob(long failingJobId) {
    AtomicBoolean failed = new AtomicBoolean();
    doAnswer(
            invocation -> {
              Object argument = invocation.getArgument(0);
              if (argument instanceof List<?> jobIds
                  && jobIds.contains(failingJobId)
                  && failed.compareAndSet(false, true)) {
                throw new IllegalStateException("둘째 묶음 취소 실패");
              }
              return invocation.callRealMethod();
            })
        .when(spiedApplicationService())
        .cancelAppliedOfStartedJobs(any());
  }

  private long seekerPost() {
    return SeekerPostFixture.insert(jdbc, worker, "OPEN", CREATED_AT, List.of(TARGET.plusDays(10)));
  }

  private Map<String, Object> offerRow(long id) {
    return jdbc.queryForMap(
        "SELECT status, canceled_by, canceled_at FROM job_offer WHERE id = ?", id);
  }

  private ApplicationService spiedApplicationService() {
    return AopTestUtils.getUltimateTargetObject(applicationService);
  }

  private long job(String status, LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, poster, status, CREATED_AT, List.of(firstWorkDate, LAST_WORK_DATE));
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private String jobStatus(long id) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, id);
  }

  private int acceptedCount(long id) {
    return jdbc.queryForObject(
        "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?", Integer.class, id);
  }

  private Map<String, Object> jobRow(long id) {
    return jdbc.queryForMap(
        "SELECT status, (SELECT MAX(accepted_count) FROM job_post_date d WHERE d.job_post_id ="
            + " job_post.id) AS accepted_count, updated_at FROM job_post WHERE id = ?",
        id);
  }

  private Map<String, Object> application(long id) {
    return jdbc.queryForMap(
        "SELECT status, canceled_by, canceled_at, cancel_reason FROM job_application WHERE id = ?",
        id);
  }

  private String stepStatus(long executionId, String stepName) {
    return jdbc.queryForObject(
        "SELECT STATUS FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = ?",
        String.class,
        executionId,
        stepName);
  }
}
