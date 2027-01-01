package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.config.DailyJobConfig;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.job.domain.CloseRecruitingTarget;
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
import java.util.concurrent.atomic.AtomicInteger;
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
  private static final int CHUNK_ROWS = DailyJobConfig.CLOSE_RECRUITING_CHUNK_ROWS;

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
    jdbc.update("DELETE FROM notification_outbox");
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
  @DisplayName(
      "[NOT-02] (E-14) 첫 작업일이 지난 공고의 APPLIED 지원을 모집 마감 배치가 SYSTEM 취소하면 그 작업자에게 APPLICATION_RECRUITING_CLOSED가 한 건 생기고 구인자에게는 알림이 없고 ACCEPTED 지원에는 이 알림이 없다")
  void closeRecruitingNotifiesCanceledWorker() {
    long job = job("OPEN", TARGET);
    long applied = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");
    long accepted = ApplicationFixture.insert(jdbc, job, otherWorker, "ACCEPTED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(notifications(worker))
        .containsExactly(
            Map.of(
                "type",
                "APPLICATION_RECRUITING_CLOSED",
                "message",
                "\"사과 수확 일손\" 공고 지원이 첫 작업일까지 수락되지 않아 자동으로 취소되었습니다.",
                "job_post_id",
                job,
                "application_id",
                applied));
    assertThat(notifications(poster)).isEmpty();
    assertThat(closeNotices(accepted)).isZero();
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-14, E-27) 가득 찬 날짜를 골라 기다리던 APPLIED 지원도 모집 마감 배치가 취소하면 작업자에게 APPLICATION_RECRUITING_CLOSED가 한 건 생긴다")
  void closeRecruitingNotifiesWaitingWorker() {
    long job = job("CLOSED", TARGET.minusDays(1));
    JobFixture.fill(jdbc, job);
    long waiting = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(waiting)).containsEntry("status", "CANCELED");
    assertThat(notifications(worker))
        .extracting(row -> row.get("type"), row -> row.get("application_id"))
        .containsExactly(tuple("APPLICATION_RECRUITING_CLOSED", waiting));
  }

  @Test
  @DisplayName("[NOT-02] (E-14) 한 묶음에서 제목이 다른 두 공고의 지원을 취소하면 알림 문구에 각자 지원한 공고의 제목이 들어간다")
  void closeRecruitingNoticeUsesTitleOfEachJob() {
    long apple = job("OPEN", TARGET);
    long grape = job("CLOSED", TARGET);
    jdbc.update("UPDATE job_post SET title = '포도 봉지 씌우기' WHERE id = ?", grape);
    ApplicationFixture.insert(jdbc, apple, worker, "APPLIED");
    ApplicationFixture.insert(jdbc, grape, otherWorker, "APPLIED");
    assertThat(dailyBatchTasks.closeRecruitingChunks(TARGET, CHUNK_ROWS))
        .containsExactly(List.of(apple, grape));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(notifications(worker))
        .extracting(row -> row.get("message"))
        .containsExactly("\"사과 수확 일손\" 공고 지원이 첫 작업일까지 수락되지 않아 자동으로 취소되었습니다.");
    assertThat(notifications(otherWorker))
        .extracting(row -> row.get("message"))
        .containsExactly("\"포도 봉지 씌우기\" 공고 지원이 첫 작업일까지 수락되지 않아 자동으로 취소되었습니다.");
  }

  @Test
  @DisplayName(
      "[NOT-04] 모집 마감 배치가 00:10에 만든 APPLICATION_RECRUITING_CLOSED는 notification_outbox에 알림마다 한 행이고 send_after가 그날 09:00이다")
  void closeRecruitingNoticeIsPushedAtNine() {
    doReturn(Instant.parse("2031-03-31T15:10:00Z")).when(clock).instant();
    long job = job("OPEN", TARGET);
    long first = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");
    long second = ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED");

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForList(
                "SELECT n.application_id, o.member_id, o.type, o.status, o.send_after"
                    + " FROM notification n JOIN notification_outbox o ON o.notification_id = n.id"
                    + " ORDER BY n.application_id"))
        .containsExactly(
            Map.of(
                "application_id",
                first,
                "member_id",
                worker,
                "type",
                "APPLICATION_RECRUITING_CLOSED",
                "status",
                "PENDING",
                "send_after",
                LocalDateTime.of(2031, 4, 1, 9, 0)),
            Map.of(
                "application_id",
                second,
                "member_id",
                otherWorker,
                "type",
                "APPLICATION_RECRUITING_CLOSED",
                "status",
                "PENDING",
                "send_after",
                LocalDateTime.of(2031, 4, 1, 9, 0)));
  }

  @Test
  @DisplayName(
      "[BAT-01] 한 번 COMPLETED된 targetDate로 다음 날 다시 실행해도 APPLICATION_RECRUITING_CLOSED는 지원마다 한 건 그대로다")
  void rerunAfterCompletedKeepsOneNoticePerApplication() {
    long job = job("OPEN", TARGET);
    long first = ApplicationFixture.insert(jdbc, job, worker, "APPLIED");
    long second = ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED");
    JobExecution completed = runAndWait(TARGET);
    assertThat(completed.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution rerun = runAndWait(TARGET);

    assertThat(rerun.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(closeNotices(first)).isEqualTo(1);
    assertThat(closeNotices(second)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Integer.class))
        .isEqualTo(2);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) CLOSE_RECRUITING 둘째 묶음이 지원을 취소하고 알림을 만든 뒤 실패하면 첫 묶음의 취소와 알림은 남고 둘째 묶음의 취소와 알림은 롤백되며, 같은 targetDate로 다시 실행하면 남은 지원만 취소해 알림이 지원마다 정확히 한 건이다")
  void chunkFailureAfterNoticeRollsBackNoticeAndRestartNotifiesOnce() {
    int firstAppliedCount = firstChunkRows() - 1;
    int secondAppliedCount = secondChunkRows() - 1;
    List<Long> workers = bulkWorkers(Math.max(firstAppliedCount, secondAppliedCount));
    long firstJob = job("OPEN", TARGET);
    long secondJob = job("OPEN", TARGET);
    List<Long> firstApplied = insertApplied(firstJob, workers, firstAppliedCount);
    List<Long> secondApplied = insertApplied(secondJob, workers, secondAppliedCount);
    assertThat(dailyBatchTasks.closeRecruitingChunks(TARGET, CHUNK_ROWS))
        .containsExactly(List.of(firstJob), List.of(secondJob));
    AtomicInteger calls = new AtomicInteger();
    doAnswer(
            invocation -> {
              Object canceled = invocation.callRealMethod();
              if (calls.incrementAndGet() == 2) {
                throw new IllegalStateException("둘째 묶음이 알림을 만든 뒤 실패");
              }
              return canceled;
            })
        .when(spiedApplicationService())
        .cancelAppliedOfStartedJobs(any());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(stepStatus(failed.getId(), "CLOSE_RECRUITING")).isEqualTo("FAILED");
    assertThat(firstApplied)
        .allSatisfy(id -> {
          assertThat(application(id)).containsEntry("status", "CANCELED");
          assertThat(closeNotices(id)).isEqualTo(1);
        });
    assertThat(jobStatus(secondJob)).isEqualTo("OPEN");
    assertThat(secondApplied)
        .allSatisfy(id -> {
          assertThat(application(id)).containsEntry("status", "APPLIED");
          assertThat(closeNotices(id)).isZero();
        });
    assertThat(outboxCount()).isEqualTo(firstAppliedCount);

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(firstApplied).allSatisfy(id -> assertThat(closeNotices(id)).isEqualTo(1));
    assertThat(secondApplied)
        .allSatisfy(id -> {
          assertThat(application(id))
              .containsEntry("status", "CANCELED")
              .containsEntry("canceled_by", "SYSTEM");
          assertThat(closeNotices(id)).isEqualTo(1);
        });
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Integer.class))
        .isEqualTo(firstAppliedCount + secondAppliedCount);
    assertThat(outboxCount()).isEqualTo(firstAppliedCount + secondAppliedCount);
  }

  @Test
  @DisplayName("[BAT-01] (E-14) 한 묶음에서 지원 30건을 취소해도 알림 INSERT는 한 번이고 알림은 지원마다 한 건이다")
  void closeRecruitingInsertsNoticesOfChunkAtOnce() {
    int count = 30;
    List<Long> workers = bulkWorkers(count);
    long job = job("OPEN", TARGET);
    List<Long> applied = insertApplied(job, workers, count);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    verify(notificationMapper, times(1)).insert(anyList());
    assertThat(applied).allSatisfy(id -> assertThat(closeNotices(id)).isEqualTo(1));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Integer.class))
        .isEqualTo(count);
  }

  @Test
  @DisplayName("[NOT-02] 공고 제목 조회는 공고 id가 없으면 쿼리 없이 빈 결과를 돌려준다")
  void findTitlesOfNoJobsSkipsQuery() {
    Map<Long, String> titles = jobService.findTitles(List.of());

    assertThat(titles).isEmpty();
    verify(jobMapper, never()).findTitles(any());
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
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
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
            "COMPLETE_POSTS",
            "RETRY_EXPIRE_APPLICATIONS");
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
      "[BAT-01] (E-14) 첫 작업일이 지난 HIDDEN·PENDING·REJECTED 공고는 cancelAppliedOfStartedJobs의 대상 공고 id 목록에 들지 않는다")
  void hiddenJobsAreNotTargets() {
    long open = job("OPEN", TARGET);
    long closed = job("CLOSED", TARGET.minusDays(1));
    long hidden = job("HIDDEN", TARGET.minusDays(1));
    long pending = job("PENDING", TARGET.minusDays(1));
    long rejected = job("REJECTED", TARGET.minusDays(1));
    long canceled = ApplicationFixture.insert(jdbc, open, worker, "APPLIED");
    ApplicationFixture.insert(jdbc, closed, worker, "APPLIED");
    long hiddenApplied = ApplicationFixture.insert(jdbc, hidden, worker, "APPLIED");
    long pendingApplied = ApplicationFixture.insert(jdbc, pending, worker, "APPLIED");
    long rejectedApplied = ApplicationFixture.insert(jdbc, rejected, worker, "APPLIED");
    List<List<CloseRecruitingTarget>> targetRows = new ArrayList<>();
    doAnswer(
            invocation -> {
              @SuppressWarnings("unchecked")
              List<CloseRecruitingTarget> rows =
                  (List<CloseRecruitingTarget>)
                      Mockito.mockingDetails(jobMapper)
                          .getMockCreationSettings()
                          .getDefaultAnswer()
                          .answer(invocation);
              targetRows.add(rows);
              return rows;
            })
        .when(jobMapper)
        .findCloseRecruitingTargets(any());

    List<CloseRecruitingTarget> targets = jobService.findCloseRecruitingTargets(TARGET);
    List<Long> ids = targets.stream().map(CloseRecruitingTarget::jobPostId).toList();
    int count =
        new TransactionTemplate(transactionManager)
            .execute(s -> applicationService.cancelAppliedOfStartedJobs(ids));

    assertThat(count).isEqualTo(2);
    assertThat(targetRows).hasSize(1);
    assertThat(ids).containsExactlyInAnyOrder(open, closed);
    assertThat(ids).doesNotContain(hidden, pending, rejected);
    assertThat(application(canceled))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_at", CANCELED_AT);
    assertThat(application(hiddenApplied)).containsEntry("status", "APPLIED");
    assertThat(application(pendingApplied)).containsEntry("status", "APPLIED");
    assertThat(application(rejectedApplied)).containsEntry("status", "APPLIED");
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) (E-26) CLOSE_RECRUITING 둘째 묶음에서 예외가 나면 첫 묶음 공고는 CLOSED이고 APPLIED·OFFERED가 0건이며 둘째 묶음 공고는 OPEN이고 APPLIED·OFFERED가 그대로이고 EXPIRE_APPLICATIONS는 실행되지 않는다")
  void closeRecruitingChunkFailureRollsBackOnlySecondChunk() {
    int firstChunkRows = firstChunkRows();
    int aRows = firstChunkRows - 3;
    int bRows = 3;
    int cRows = CHUNK_ROWS - firstChunkRows + 1;
    int dRows = 3;
    int aAppliedCount = aRows - 2;
    int bAppliedCount = bRows - 2;
    int cAppliedCount = cRows - 2;
    int dAppliedCount = dRows - 2;
    long seekerPost = seekerPost();
    List<Long> workers = bulkWorkers(Math.max(aAppliedCount, cAppliedCount));
    long a = job("OPEN", TARGET);
    long b = job("OPEN", TARGET);
    long c = job("OPEN", TARGET);
    long d = job("OPEN", TARGET);
    List<Long> aApplied = insertApplied(a, workers, aAppliedCount);
    List<Long> bApplied = insertApplied(b, workers, bAppliedCount);
    List<Long> cApplied = insertApplied(c, workers, cAppliedCount);
    List<Long> dApplied = insertApplied(d, workers, dAppliedCount);
    long aOffer = JobOfferFixture.insert(jdbc, a, seekerPost, poster, otherWorker, "OFFERED");
    long bOffer = JobOfferFixture.insert(jdbc, b, seekerPost, poster, otherWorker, "OFFERED");
    long cOffer = JobOfferFixture.insert(jdbc, c, seekerPost, poster, otherWorker, "OFFERED");
    long dOffer = JobOfferFixture.insert(jdbc, d, seekerPost, poster, otherWorker, "OFFERED");
    assertThat(dailyBatchTasks.closeRecruitingChunks(TARGET, CHUNK_ROWS))
        .containsExactly(List.of(a, b), List.of(c, d));
    failCancelForJob(d);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(stepStatus(execution.getId(), "CLOSE_RECRUITING")).isEqualTo("FAILED");
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .doesNotContain("EXPIRE_APPLICATIONS");
    for (long jobId : List.of(a, b)) {
      assertThat(jobStatus(jobId)).isEqualTo("CLOSED");
    }
    assertThat(aApplied)
        .allSatisfy(id ->
            assertThat(application(id))
                .containsEntry("status", "CANCELED")
                .containsEntry("canceled_by", "SYSTEM"));
    assertThat(bApplied)
        .allSatisfy(id ->
            assertThat(application(id))
                .containsEntry("status", "CANCELED")
                .containsEntry("canceled_by", "SYSTEM"));
    assertThat(offerRow(aOffer))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(offerRow(bOffer))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    for (long jobId : List.of(c, d)) {
      assertThat(jobStatus(jobId)).isEqualTo("OPEN");
    }
    assertThat(cApplied)
        .allSatisfy(id -> assertThat(application(id)).containsEntry("status", "APPLIED"));
    assertThat(dApplied)
        .allSatisfy(id -> assertThat(application(id)).containsEntry("status", "APPLIED"));
    assertThat(offerRow(cOffer)).containsEntry("status", "OFFERED");
    assertThat(offerRow(dOffer)).containsEntry("status", "OFFERED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id IN (?, ?) AND status ="
                    + " 'APPLIED'",
                Integer.class,
                a,
                b))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer WHERE job_post_id IN (?, ?) AND status ="
                    + " 'OFFERED'",
                Integer.class,
                a,
                b))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status ="
                    + " 'APPLIED'",
                Integer.class,
                c))
        .isEqualTo(cAppliedCount);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ? AND status ="
                    + " 'APPLIED'",
                Integer.class,
                d))
        .isEqualTo(dAppliedCount);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer WHERE job_post_id IN (?, ?) AND status ="
                    + " 'OFFERED'",
                Integer.class,
                c,
                d))
        .isEqualTo(2);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-14) (E-26) CLOSE_RECRUITING 실패 뒤 같은 targetDate로 다시 실행하면 남은 묶음만 처리해 첫 묶음 지원의 canceled_at은 그대로이고 모두 CLOSED이며 APPLICATION_EXPIRED 알림은 0건이다")
  void closeRecruitingChunkFailureRestartProcessesRemaining() {
    int firstRows = firstChunkRows();
    int secondRows = secondChunkRows();
    int firstAppliedCount = firstRows - 2;
    int secondAppliedCount = secondRows - 2;
    long seekerPost = seekerPost();
    List<Long> workers = bulkWorkers(Math.max(firstAppliedCount, secondAppliedCount));
    long firstJob = job("OPEN", TARGET);
    long secondJob = job("OPEN", TARGET);
    List<Long> firstApplied = insertApplied(firstJob, workers, firstAppliedCount);
    List<Long> secondApplied = insertApplied(secondJob, workers, secondAppliedCount);
    long firstOffer =
        JobOfferFixture.insert(jdbc, firstJob, seekerPost, poster, otherWorker, "OFFERED");
    long secondOffer =
        JobOfferFixture.insert(jdbc, secondJob, seekerPost, poster, otherWorker, "OFFERED");
    failCancelForJob(secondJob);
    JobExecution failed = runAndWait(TARGET);
    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(jobStatus(firstJob)).isEqualTo("CLOSED");
    assertThat(jobStatus(secondJob)).isEqualTo("CLOSED");
    assertThat(firstApplied)
        .allSatisfy(id ->
            assertThat(application(id))
                .containsEntry("status", "CANCELED")
                .containsEntry("canceled_by", "SYSTEM"));
    assertThat(secondApplied)
        .allSatisfy(id ->
            assertThat(application(id))
                .containsEntry("status", "CANCELED")
                .containsEntry("canceled_by", "SYSTEM"));
    assertThat(application(firstApplied.get(0))).containsEntry("canceled_at", CANCELED_AT);
    assertThat(offerRow(firstOffer))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(offerRow(secondOffer))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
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
    assertThat(closeStep)
        .containsEntry("READ_COUNT", (long) secondRows)
        .containsEntry("WRITE_COUNT", (long) secondRows);
  }

  @Test
  @DisplayName(
      "[BAT-01] CLOSE_RECRUITING 묶음마다 커밋해 둘째 묶음이 잠금을 기다리는 동안 첫 묶음 공고를 다른 연결이 NOWAIT로 잠글 수 있고 처리 건수 합은 공고 행 수 합과 같다")
  void closeRecruitingCommitsEachChunk() throws Exception {
    int firstRows = firstChunkRows();
    int secondRows = secondChunkRows();
    List<Long> workers = bulkWorkers(Math.max(firstRows - 1, secondRows - 1));
    long firstChunkJob = job("OPEN", TARGET);
    long blockedJob = job("OPEN", TARGET);
    insertApplied(firstChunkJob, workers, firstRows - 1);
    insertApplied(blockedJob, workers, secondRows - 1);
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
        assertThat(jobStatus(firstChunkJob)).isEqualTo("CLOSED");
        assertThat(jobStatus(blockedJob)).isEqualTo("CLOSED");
        assertThat(
                jdbc.queryForMap(
                    "SELECT READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
                        + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'CLOSE_RECRUITING'",
                    execution.getId()))
            .containsEntry("READ_COUNT", (long) CHUNK_ROWS + 1)
            .containsEntry("WRITE_COUNT", (long) CHUNK_ROWS + 1);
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

    List<Long> targets =
        dailyBatchTasks.closeRecruitingChunks(TARGET, CHUNK_ROWS).stream()
            .flatMap(List::stream)
            .toList();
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

  @Test
  @DisplayName(
      "[BAT-01] (E-14) (E-26) CLOSE_RECRUITING 대상 조회는 OPEN이면 남은 행이 없어도 행 수 1이고 CLOSED는 APPLIED 지원이나 OFFERED 제안이 있을 때만 고르며 행 수에 비대상 행을 세지 않는다")
  void closeRecruitingTargetsQueryFiltersAndCountsRows() {
    long open = job("OPEN", TARGET);
    long closedApplied = job("CLOSED", TARGET);
    long closedOffered = job("CLOSED", TARGET);
    long closedAccepted = job("CLOSED", TARGET);
    long closedCanceled = job("CLOSED", TARGET);
    long closedDeclined = job("CLOSED", TARGET);
    long pending = job("PENDING", TARGET);
    long rejected = job("REJECTED", TARGET);
    long hidden = job("HIDDEN", TARGET);
    long completed = job("COMPLETED", TARGET);
    long mixed = job("OPEN", TARGET);
    long seekerPost = seekerPost();
    List<Long> workers = bulkWorkers(10);
    ApplicationFixture.insert(jdbc, closedApplied, workers.get(0), "APPLIED");
    JobOfferFixture.insert(jdbc, closedOffered, seekerPost, poster, workers.get(0), "OFFERED");
    ApplicationFixture.insert(jdbc, closedAccepted, workers.get(0), "ACCEPTED");
    ApplicationFixture.insert(jdbc, closedCanceled, workers.get(0), "CANCELED");
    JobOfferFixture.insert(jdbc, closedDeclined, seekerPost, poster, workers.get(0), "DECLINED");
    ApplicationFixture.insert(jdbc, pending, workers.get(0), "APPLIED");
    ApplicationFixture.insert(jdbc, rejected, workers.get(0), "APPLIED");
    ApplicationFixture.insert(jdbc, hidden, workers.get(0), "APPLIED");
    ApplicationFixture.insert(jdbc, completed, workers.get(0), "APPLIED");
    ApplicationFixture.insert(jdbc, mixed, workers.get(0), "APPLIED");
    ApplicationFixture.insert(jdbc, mixed, workers.get(1), "APPLIED");
    JobOfferFixture.insert(jdbc, mixed, seekerPost, poster, workers.get(2), "OFFERED");
    JobOfferFixture.insert(jdbc, mixed, seekerPost, poster, workers.get(3), "OFFERED");
    JobOfferFixture.insert(jdbc, mixed, seekerPost, poster, workers.get(4), "OFFERED");
    ApplicationFixture.insert(jdbc, mixed, workers.get(5), "ACCEPTED");
    ApplicationFixture.insert(jdbc, mixed, workers.get(6), "CANCELED");
    JobOfferFixture.insert(jdbc, mixed, seekerPost, poster, workers.get(7), "DECLINED");
    JobOfferFixture.insert(jdbc, mixed, seekerPost, poster, workers.get(8), "CANCELED");

    List<CloseRecruitingTarget> targets = jobService.findCloseRecruitingTargets(TARGET);

    assertThat(targets)
        .containsExactly(
            new CloseRecruitingTarget(open, 1),
            new CloseRecruitingTarget(closedApplied, 2),
            new CloseRecruitingTarget(closedOffered, 2),
            new CloseRecruitingTarget(mixed, 6));
  }

  @Test
  @DisplayName(
      "[BAT-01] CLOSE_RECRUITING 대상이 0건이면 Step과 Job이 COMPLETED이고 readCount·writeCount가 0이며 묶음 작업을 부르지 않는다")
  void closeRecruitingWithNoTargetsCompletesWithZeroCounts() {
    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForMap(
                "SELECT READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
                    + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'CLOSE_RECRUITING'",
                execution.getId()))
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
    verify(dailyBatchTasks, never()).closeRecruiting(any(), anyList());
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

  private int firstChunkRows() {
    return CHUNK_ROWS / 2 + 1;
  }

  private int secondChunkRows() {
    return CHUNK_ROWS - firstChunkRows() + 1;
  }

  private List<Long> bulkWorkers(int count) {
    MemberFixture.insertMany(jdbc, "crb-bulk", count, "ACTIVE");
    return jdbc.queryForList(
        "SELECT id FROM member WHERE email LIKE 'crb-bulk%@farm.com' ORDER BY id", Long.class);
  }

  private List<Long> insertApplied(long jobId, List<Long> workers, int count) {
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      ids.add(ApplicationFixture.insert(jdbc, jobId, workers.get(i), "APPLIED"));
    }
    return ids;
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

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, job_post_id, application_id FROM notification WHERE member_id = ?"
            + " ORDER BY id",
        memberId);
  }

  private int outboxCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification_outbox o JOIN notification n ON n.id ="
            + " o.notification_id",
        Integer.class);
  }

  private int closeNotices(long applicationId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE type = 'APPLICATION_RECRUITING_CLOSED'"
            + " AND application_id = ?",
        Integer.class,
        applicationId);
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
