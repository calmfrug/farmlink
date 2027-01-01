package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.domain.DailyStep;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;

@ExtendWith(OutputCaptureExtension.class)
class ExpireApplicationsBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-04-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime DEADLINE_APPLIED_AT = LocalDateTime.of(2031, 3, 28, 9, 0);
  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 4, 1, 12, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  private long poster;
  private long worker;
  private long otherWorker;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "eab-poster@farm.com", "USER", "ACTIVE");
    worker = MemberFixture.insert(jdbc, passwordEncoder, "eab-worker@farm.com", "USER", "ACTIVE");
    otherWorker =
        MemberFixture.insert(jdbc, passwordEncoder, "eab-other@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(spiedApplicationService());
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'eab-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-07] 지원일 + 3일 = targetDate이고 첫 작업일이 targetDate보다 뒤인 APPLIED 지원은 배치 실행 뒤 CANCELED(SYSTEM, cancel_reason NULL)이고 작업자에게 APPLICATION_EXPIRED가 한 건 생기며 구인자에게는 알림이 없다")
  void expiresOnDeadline() {
    long job = job("OPEN", TARGET.plusDays(2));
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(application))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM")
        .containsEntry("canceled_at", CANCELED_AT)
        .containsEntry("cancel_reason", null);
    assertThat(notifications(worker))
        .singleElement()
        .satisfies(n ->
            assertThat(n)
                .containsEntry("type", "APPLICATION_EXPIRED")
                .containsEntry("application_id", application)
                .containsEntry("job_post_id", job)
                .containsEntry("message", "\"사과 수확 일손\" 공고 지원이 구인자의 답이 없어 자동으로 취소되었습니다."));
    assertThat(notifications(poster)).isEmpty();
  }

  @Test
  @DisplayName("[APP-07] 지원일 + 3일 = targetDate + 1인 APPLIED 지원은 배치 실행 뒤 APPLIED 그대로이고 알림이 없다")
  void dayBeforeDeadlineStays() {
    long job = job("OPEN", TARGET.plusDays(2));
    long application =
        ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT.plusDays(1));

    runAndWait(TARGET);

    assertThat(application(application)).containsEntry("status", "APPLIED");
    assertThat(notifications(worker)).isEmpty();
  }

  @Test
  @DisplayName("[APP-07] 지원일 + 3일 < targetDate인 APPLIED 지원은 배치가 하루 걸러도 취소되고 알림이 한 건이다")
  void overdueIsExpired() {
    long job = job("OPEN", TARGET.plusDays(2));
    long application =
        ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT.minusDays(2));

    runAndWait(TARGET);

    assertThat(application(application))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(notifications(worker)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[APP-07] 같은 날 00:00:00과 23:59:59에 지원한 APPLIED 지원 둘은 취소되고 다음 날 00:00:00에 지원한 지원은 APPLIED로 남는다")
  void dateBoundaryIsMidnight() {
    long job = job("OPEN", TARGET.plusDays(2));
    LocalDate day = TARGET.minusDays(3);
    long first = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", day.atStartOfDay());
    long second =
        ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED", day.atTime(23, 59, 59));
    long poster2 = MemberFixture.insert(jdbc, passwordEncoder, "eab-w3@farm.com", "USER", "ACTIVE");
    long third =
        ApplicationFixture.insert(jdbc, job, poster2, "APPLIED", day.plusDays(1).atStartOfDay());

    runAndWait(TARGET);

    assertThat(application(first)).containsEntry("status", "CANCELED");
    assertThat(application(second)).containsEntry("status", "CANCELED");
    assertThat(application(third)).containsEntry("status", "APPLIED");
  }

  @Test
  @DisplayName(
      "[APP-07] (E-27) 고른 날짜 중 가득 찬 날짜가 있는 대기 APPLIED 지원은 기한이 지나도 APPLIED 그대로이고 알림이 없으며 EXPIRE_APPLICATIONS writeCount에 세지 않는다")
  void waitingApplicationStays() {
    long job = job("OPEN", TARGET.plusDays(2));
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        job,
        TARGET.plusDays(2));
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(application)).containsEntry("status", "APPLIED");
    assertThat(notifications(worker)).isEmpty();
    assertThat(expireStep(execution.getId())).containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName("[BAT-01] EXPIRE_APPLICATIONS 청크에서 잠근 뒤 건너뛴 지원은 writeCount에 세지 않고 알림도 만들지 않는다")
  void skippedTargetIsExcludedFromWriteCount() {
    long waitingJob = job("OPEN", TARGET.plusDays(2));
    long waiting =
        ApplicationFixture.insert(jdbc, waitingJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    jdbc.update("UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ?", waitingJob);
    long expirableJob = job("OPEN", TARGET.plusDays(2));
    long expirable =
        ApplicationFixture.insert(jdbc, expirableJob, otherWorker, "APPLIED", DEADLINE_APPLIED_AT);
    doReturn(
            List.of(
                new ExpirableApplication(expirable, expirableJob),
                new ExpirableApplication(waiting, waitingJob)))
        .when(spiedApplicationService())
        .findExpireTargets(TARGET);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(waiting)).containsEntry("status", "APPLIED");
    assertThat(notifications(worker)).isEmpty();
    assertThat(application(expirable))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(notifications(otherWorker)).hasSize(1);
    assertThat(expireStep(execution.getId()))
        .containsEntry("READ_COUNT", 2L)
        .containsEntry("WRITE_COUNT", 1L);
  }

  @Test
  @DisplayName(
      "[APP-07] (E-28) 가득 찬 날짜의 대기 APPLIED 지원이 ACCEPTED 지원의 취소 뒤 자동 승계에서 다른 공고의 ACCEPTED 근무와 날짜가 겹쳐 건너뛰어지면 배치 전에는 APPLIED이고 기한이 지난 targetDate의 배치 실행 뒤 CANCELED(SYSTEM)이며 작업자에게 APPLICATION_EXPIRED 한 건과 다른 공고 ACCEPTED 지원의 WORK_REMINDER 한 건이 생긴다")
  void skippedBySuccessionIsExpired() {
    LocalDate date = TARGET.plusDays(2);
    long job =
        JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(date, TARGET.plusDays(3)));
    jdbc.update("UPDATE job_post SET headcount = 1 WHERE id = ?", job);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ? AND work_date = ?",
        job,
        date);
    long accepted =
        ApplicationFixture.insert(
            jdbc, job, otherWorker, "ACCEPTED", DEADLINE_APPLIED_AT, List.of(date));
    WorkScheduleFixture.pending(jdbc, accepted, otherWorker, date);
    long waiting =
        ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT, List.of(date));
    long otherJob = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(date));
    long conflicting =
        ApplicationFixture.insert(jdbc, otherJob, worker, "ACCEPTED", DEADLINE_APPLIED_AT);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", otherJob);
    WorkScheduleFixture.pending(jdbc, conflicting, worker, date);

    applicationService.cancel(accepted, otherWorker, "일정이 바뀌었습니다.");

    assertThat(application(accepted)).containsEntry("status", "CANCELED");
    assertThat(application(waiting)).containsEntry("status", "APPLIED");
    assertThat(application(conflicting)).containsEntry("status", "ACCEPTED");

    runAndWait(TARGET);

    assertThat(application(waiting))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(notifications(worker))
        .containsExactly(
            Map.of(
                "type",
                "APPLICATION_EXPIRED",
                "message",
                "\"사과 수확 일손\" 공고 지원이 구인자의 답이 없어 자동으로 취소되었습니다.",
                "job_post_id",
                job,
                "application_id",
                waiting),
            Map.of(
                "type",
                "WORK_REMINDER",
                "message",
                "내일(4/2) \"사과 수확 일손\" 일이 있어요. 시간과 장소를 확인하세요.",
                "job_post_id",
                otherJob,
                "application_id",
                conflicting));
  }

  @Test
  @DisplayName(
      "[APP-07] 첫 작업일 <= targetDate이고 지원일 + 3일 <= targetDate인 APPLIED 지원은 CANCELED(SYSTEM)이고 작업자는 만료 알림 없이 APPLICATION_RECRUITING_CLOSED 한 건만 받는다(E-14가 먼저 취소한다)")
  void startedJobIsCanceledByCloseRecruiting() {
    long job = job("OPEN", TARGET);
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);

    runAndWait(TARGET);

    assertThat(application(application))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(notifications(worker))
        .extracting(row -> row.get("type"), row -> row.get("application_id"))
        .containsExactly(tuple("APPLICATION_RECRUITING_CLOSED", application));
  }

  @Test
  @DisplayName(
      "[APP-07] 지원일 + 3일 <= targetDate인 ACCEPTED·REJECTED·CANCELED·COMPLETED 지원은 배치 실행 뒤 바뀌지 않고 APPLICATION_EXPIRED가 없으며 ACCEPTED 지원에만 WORK_REMINDER가 한 건 생긴다")
  void otherStatusesAreUntouched() {
    long job = job("OPEN", TARGET.plusDays(2));
    long[] ids = new long[4];
    String[] statuses = {"ACCEPTED", "REJECTED", "CANCELED", "COMPLETED"};
    for (int i = 0; i < statuses.length; i++) {
      long member =
          MemberFixture.insert(jdbc, passwordEncoder, "eab-s" + i + "@farm.com", "USER", "ACTIVE");
      ids[i] = ApplicationFixture.insert(jdbc, job, member, statuses[i], DEADLINE_APPLIED_AT);
    }

    runAndWait(TARGET);

    for (int i = 0; i < statuses.length; i++) {
      assertThat(application(ids[i])).containsEntry("status", statuses[i]);
    }
    assertThat(jdbc.queryForList("SELECT type, application_id FROM notification"))
        .containsExactly(Map.of("type", "WORK_REMINDER", "application_id", ids[0]));
  }

  @Test
  @DisplayName(
      "[APP-07] 한 날짜가 수락된 지원으로 가득 찬 OPEN 공고에서 자리가 있는 날짜만 고른 APPLIED 지원이 응답 기한으로 취소돼도 공고의 날짜별 accepted_count와 status가 그대로다")
  void expireDoesNotChangeAcceptedCount() {
    long job = job("OPEN", TARGET.plusDays(2));
    jdbc.update("UPDATE job_post SET headcount = 1 WHERE id = ?", job);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ? AND work_date = ?",
        job,
        TARGET.plusDays(2));
    long accepted =
        ApplicationFixture.insert(
            jdbc, job, otherWorker, "ACCEPTED", DEADLINE_APPLIED_AT, List.of(TARGET.plusDays(2)));
    long applied =
        ApplicationFixture.insert(
            jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT, List.of(TARGET.plusDays(1)));

    runAndWait(TARGET);

    assertThat(application(applied)).containsEntry("status", "CANCELED");
    assertThat(application(accepted)).containsEntry("status", "ACCEPTED");
    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, job))
        .isEqualTo("OPEN");
    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
                Integer.class,
                job))
        .containsExactly(0, 1);
  }

  @Test
  @DisplayName(
      "[BAT-01] 한 번 COMPLETED된 targetDate로 다시 실행하면 APPLICATION_EXPIRED 행 수가 그대로이고 EXPIRE_APPLICATIONS writeCount가 0이다")
  void rerunIsIdempotent() {
    long job = job("OPEN", TARGET.plusDays(2));
    ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);
    JobExecution first = runAndWait(TARGET);
    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
    assertThat(notifications(worker)).hasSize(1);
    assertThat(expireStep(second.getId())).containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName(
      "[BAT-01] 배치 실행 뒤 steps 이름이 CLOSE_RECRUITING, EXPIRE_APPLICATIONS, AUTO_ATTENDANCE, ATTENDANCE_NOTICE, COMPLETE_POSTS, RETRY_EXPIRE_APPLICATIONS, GRADE, STATS, RESTORE_BLINDED, REMIND_WORK, COLLECT_WEATHER, ALERT_WEATHER, REENCRYPT_PHONE, REENCRYPT_HISTORY_PHONE, PURGE_WITHDRAWN, PURGE_NOTIFICATIONS 순서이고 EXPIRE_APPLICATIONS의 readCount는 읽은 대상 수, writeCount는 취소한 건수다")
  void stepOrderAndCounts() {
    long job = job("OPEN", TARGET.plusDays(2));
    ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);
    ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED", DEADLINE_APPLIED_AT);

    JobExecution execution = runAndWait(TARGET);

    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
            "ATTENDANCE_NOTICE",
            "COMPLETE_POSTS",
            "RETRY_EXPIRE_APPLICATIONS",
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
    assertThat(expireStep(execution.getId()))
        .containsEntry("READ_COUNT", 2L)
        .containsEntry("WRITE_COUNT", 2L);
  }

  @Test
  @DisplayName(
      "[BAT-01] EXPIRE_APPLICATIONS가 예외로 실패하면 Job이 FAILED이고 AUTO_ATTENDANCE가 실행되지 않으며 지원과 알림이 롤백되고 정상으로 돌려 다시 실행하면 EXPIRE_APPLICATIONS부터 돈다")
  void failureRollsBackAndRestarts() {
    long job = job("OPEN", TARGET.plusDays(2));
    long application = ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);
    doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw new IllegalStateException("E-31 취소 실패");
            })
        .doCallRealMethod()
        .when(spiedApplicationService())
        .expireUnanswered(any());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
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
    assertThat(application(application)).containsEntry("status", "APPLIED");
    assertThat(notifications(worker)).isEmpty();

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId()))
        .containsExactly(
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
            "ATTENDANCE_NOTICE",
            "COMPLETE_POSTS",
            "RETRY_EXPIRE_APPLICATIONS");
    assertThat(application(application)).containsEntry("status", "CANCELED");
    assertThat(notifications(worker)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) 대상이 청크 크기를 넘으면 여러 청크로 나뉘어 모두 취소되고 지원마다 APPLICATION_EXPIRED가 한 건 생기며 readCount와 writeCount가 대상 수와 같다")
  void expiresAcrossMultipleChunks() {
    int count = 51;
    long[] applications = new long[count];
    for (int i = 0; i < count; i++) {
      long job = job("OPEN", TARGET.plusDays(2));
      applications[i] =
          ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);
    }

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    ArgumentCaptor<List<ExpirableApplication>> chunks = ArgumentCaptor.captor();
    verify(spiedApplicationService(), times(2)).expireUnanswered(chunks.capture());
    assertThat(chunks.getAllValues()).extracting(List::size).containsExactly(50, 1);
    for (long application : applications) {
      assertThat(application(application))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
    }
    assertThat(notifications(worker)).hasSize(count);
    assertThat(
            notifications(worker).stream().map(row -> row.get("application_id")).distinct().count())
        .isEqualTo(count);
    assertThat(expireStep(execution.getId()))
        .containsEntry("READ_COUNT", (long) count)
        .containsEntry("WRITE_COUNT", (long) count);
  }

  @Test
  @DisplayName(
      "[BAT-01] EXPIRE_APPLICATIONS의 두 번째 청크가 실패하면 첫 청크의 취소와 알림은 남고 실패한 청크의 취소와 알림은 롤백되며 Step과 Job이 FAILED이고 AUTO_ATTENDANCE가 실행되지 않는다. 같은 targetDate로 다시 실행하면 같은 JobInstance로 EXPIRE_APPLICATIONS부터 돌고 남은 지원만 처리해 알림이 지원마다 정확히 한 건이다")
  void secondChunkFailureRollsBackThatChunkAndRestarts() {
    int count = 51;
    long[] applications = new long[count];
    for (int i = 0; i < count; i++) {
      long job = job("OPEN", TARGET.plusDays(2));
      applications[i] =
          ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);
    }
    AtomicInteger calls = new AtomicInteger();
    doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              if (calls.incrementAndGet() == 2) {
                throw new IllegalStateException("두 번째 청크 실패");
              }
              return result;
            })
        .when(spiedApplicationService())
        .expireUnanswered(any());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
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
    assertThat(expireStep(failed.getId())).containsEntry("STATUS", "FAILED");
    for (int i = 0; i < 50; i++) {
      assertThat(application(applications[i]))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
    }
    assertThat(application(applications[50])).containsEntry("status", "APPLIED");
    assertThat(notifications(worker)).hasSize(50);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE application_id = ?",
                Integer.class,
                applications[50]))
        .isZero();

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId()))
        .containsExactly(
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
            "ATTENDANCE_NOTICE",
            "COMPLETE_POSTS",
            "RETRY_EXPIRE_APPLICATIONS");
    assertThat(expireStep(restarted.getId()))
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
    for (long application : applications) {
      assertThat(application(application))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM notification WHERE application_id = ?",
                  Integer.class,
                  application))
          .isEqualTo(1);
    }
    assertThat(notifications(worker)).hasSize(count);
  }

  @Test
  @DisplayName(
      "[APP-07] (E-31) 여러 작업자의 지원을 만료하면 지원마다 APPLICATION_EXPIRED 알림이 한 건이고 notification_outbox는 알림마다 정확히 한 행으로 notification_id·member_id·type이 자기 알림과 같다")
  void outboxRowsMatchNotifications() {
    long firstJob = job("OPEN", TARGET.plusDays(2));
    long secondJob = job("OPEN", TARGET.plusDays(2));
    long thirdJob = job("OPEN", TARGET.plusDays(2));
    long first = ApplicationFixture.insert(jdbc, firstJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long second =
        ApplicationFixture.insert(jdbc, secondJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long third =
        ApplicationFixture.insert(jdbc, thirdJob, otherWorker, "APPLIED", DEADLINE_APPLIED_AT);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    List<Map<String, Object>> notifications =
        jdbc.queryForList(
            "SELECT id, member_id, type, application_id FROM notification"
                + " WHERE type = 'APPLICATION_EXPIRED' ORDER BY id");
    assertThat(notifications).hasSize(3);
    assertThat(notifications)
        .extracting(row ->
            Map.of("application_id", row.get("application_id"), "member_id", row.get("member_id")))
        .containsExactly(
            Map.of("application_id", first, "member_id", worker),
            Map.of("application_id", second, "member_id", worker),
            Map.of("application_id", third, "member_id", otherWorker));
    List<Map<String, Object>> outboxes =
        jdbc.queryForList(
            "SELECT notification_id, member_id, type FROM notification_outbox ORDER BY id");
    assertThat(outboxes).hasSize(3);
    assertThat(outboxes)
        .extracting(row -> row.get("notification_id"))
        .doesNotHaveDuplicates()
        .containsExactlyInAnyOrderElementsOf(
            notifications.stream().map(row -> row.get("id")).toList());
    for (Map<String, Object> outbox : outboxes) {
      Map<String, Object> notification =
          notifications.stream()
              .filter(row -> row.get("id").equals(outbox.get("notification_id")))
              .findFirst()
              .orElseThrow();
      assertThat(outbox)
          .containsEntry("member_id", notification.get("member_id"))
          .containsEntry("type", notification.get("type"));
    }
  }

  @Test
  @DisplayName(
      "[APP-07] 다른 연결이 id가 큰 공고를 잠근 채 배치를 돌리면 EXPIRE_APPLICATIONS와 뒤 단계는 COMPLETED이고 RETRY_EXPIRE_APPLICATIONS와 Job만 FAILED이며 잠기지 않은 공고의 지원만 취소되어 알림이 한 건이며 잠긴 공고의 지원은 APPLIED로 남고 readCount=2, writeCount=1, 로그에 뺀 지원 수와 공고 id가 남는다")
  void skipsLockedJobAndLogsSkippedCount(CapturedOutput output) throws Exception {
    long freeJob = job("OPEN", TARGET.plusDays(5));
    long heldJob = job("OPEN", TARGET.plusDays(5));
    long freeApplication =
        ApplicationFixture.insert(jdbc, freeJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long heldApplication =
        ApplicationFixture.insert(jdbc, heldJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    Connection holder = openLockHolder();
    try {
      lockJob(holder, heldJob);

      JobExecution execution = runAndWait(TARGET);

      assertThat(freeJob).isLessThan(heldJob);
      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(retryStep(execution.getId()))
          .containsEntry("STATUS", "FAILED")
          .containsEntry("READ_COUNT", 0L)
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(
              jdbc.queryForList(
                  "SELECT STEP_NAME FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID = ? AND STATUS = 'COMPLETED'",
                  String.class,
                  execution.getId()))
          .hasSize(DailyStep.values().length - 1)
          .doesNotContain("RETRY_EXPIRE_APPLICATIONS");
      assertThat(expireStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("READ_COUNT", 2L)
          .containsEntry("WRITE_COUNT", 1L);
      assertThat(application(freeApplication))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
      assertThat(notifications(worker)).hasSize(1);
      assertThat(notificationCount(freeApplication)).isEqualTo(1);
      assertThat(notificationCount(heldApplication)).isZero();
      assertThat(output.getOut())
          .containsPattern(
              ("WARN .*ApplicationService - 응답 기한 만료 공고 일부를 잠그지 못해 건너뜁니다\\."
                      + " applicationCount=1, jobPostIds=\\[%d\\]")
                  .formatted(heldJob))
          .containsPattern(
              "응답 기한이 지난 지원이 잠겨 있어 취소하지 못했습니다\\. 다음 재실행에서 다시 처리합니다\\. jobPostIds=\\[%d\\]"
                  .formatted(heldJob));
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[APP-07] 잠겨 있던 공고의 지원은 잠금을 푼 다음 날 targetDate 배치에서 취소되고 지원마다 APPLICATION_EXPIRED가 정확히 한 건이며 먼저 취소된 지원의 알림도 한 건이다")
  void skippedApplicationIsExpiredOnNextDayRun() throws Exception {
    long freeJob = job("OPEN", TARGET.plusDays(5));
    long heldJob = job("OPEN", TARGET.plusDays(5));
    long freeApplication =
        ApplicationFixture.insert(jdbc, freeJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long heldApplication =
        ApplicationFixture.insert(jdbc, heldJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    Connection holder = openLockHolder();
    try {
      lockJob(holder, heldJob);

      JobExecution first = runAndWait(TARGET);

      assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(application(freeApplication))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
      assertThat(notificationCount(freeApplication)).isEqualTo(1);
      assertThat(notificationCount(heldApplication)).isZero();
    } finally {
      rollbackAndClose(holder);
    }
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait(TARGET.plusDays(1));

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(expireStep(second.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
    assertThat(application(freeApplication))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(application(heldApplication))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(notificationCount(freeApplication)).isEqualTo(1);
    assertThat(notificationCount(heldApplication)).isEqualTo(1);
    assertThat(notifications(worker)).hasSize(2);
  }

  @Test
  @DisplayName(
      "[APP-07] 처음에 잠겨서 뺀 두 공고 중 하나의 잠금이 풀리면 같은 실행에서 그 공고의 지원을 취소하고 알림을 한 건 만들며, 계속 잠긴 공고의 지원은 APPLIED로 남고 EXPIRE_APPLICATIONS는 readCount=3, writeCount=1, RETRY_EXPIRE_APPLICATIONS는 FAILED에 writeCount=1이다")
  void retriesSkippedJobInSameRun() throws Exception {
    long freeJob = job("OPEN", TARGET.plusDays(5));
    long heldJob = job("OPEN", TARGET.plusDays(5));
    long releasedJob = job("OPEN", TARGET.plusDays(2));
    long freeApplication =
        ApplicationFixture.insert(jdbc, freeJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long heldApplication =
        ApplicationFixture.insert(jdbc, heldJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long releasedApplication =
        ApplicationFixture.insert(jdbc, releasedJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    Connection holder = openLockHolder();
    Connection releasedHolder = openLockHolder();
    try {
      lockJob(holder, heldJob);
      lockJob(releasedHolder, releasedJob);
      doAnswer(
              invocation -> {
                Object expired = invocation.callRealMethod();
                releasedHolder.rollback();
                return expired;
              })
          .when(spiedApplicationService())
          .expireUnanswered(any());

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(retryStep(execution.getId()))
          .containsEntry("STATUS", "FAILED")
          .containsEntry("READ_COUNT", 1L)
          .containsEntry("WRITE_COUNT", 1L);
      assertThat(expireStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("READ_COUNT", 3L)
          .containsEntry("WRITE_COUNT", 1L);
      assertThat(application(releasedApplication))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
      assertThat(notificationCount(freeApplication)).isEqualTo(1);
      assertThat(notificationCount(releasedApplication)).isEqualTo(1);
      assertThat(notificationCount(heldApplication)).isZero();
    } finally {
      rollbackAndClose(releasedHolder);
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] 잠겨서 뺀 공고를 다시 처리하다가 잠금이 아닌 예외가 나면 RETRY_EXPIRE_APPLICATIONS와 Job이 FAILED이고 앞의 AUTO_ATTENDANCE는 실행된다")
  void retryFailureFailsStep() throws Exception {
    long heldJob = job("OPEN", TARGET.plusDays(5));
    long heldApplication =
        ApplicationFixture.insert(jdbc, heldJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    doThrow(new IllegalStateException("재처리 실패"))
        .when(spiedApplicationService())
        .expireUnansweredOfJob(eq(heldJob), any());
    Connection holder = openLockHolder();
    try {
      lockJob(holder, heldJob);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(retryStep(execution.getId())).containsEntry("STATUS", "FAILED");
      assertThat(BatchFixture.stepNames(jdbc, execution.getId())).contains("AUTO_ATTENDANCE");
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName("[BAT-01] 재처리 중 중지 요청이 오면 다음 공고를 처리하지 않고 Job이 STOPPED다")
  void stopRequestStopsRetryBetweenJobs() throws Exception {
    long firstJob = job("OPEN", TARGET.plusDays(5));
    long secondJob = job("OPEN", TARGET.plusDays(5));
    ApplicationFixture.insert(jdbc, firstJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long secondApplication =
        ApplicationFixture.insert(jdbc, secondJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    doAnswer(
            invocation -> {
              jdbc.update(
                  "UPDATE BATCH_JOB_EXECUTION SET STATUS = 'STOPPING', VERSION = VERSION + 1"
                      + " WHERE STATUS = 'STARTED'");
              return List.of();
            })
        .when(spiedApplicationService())
        .expireUnansweredOfJob(eq(firstJob), any());
    Connection holder = openLockHolder();
    try {
      lockJob(holder, firstJob);
      lockJob(holder, secondJob);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.STOPPED);
      assertThat(retryStep(execution.getId())).containsEntry("STATUS", "STOPPED");
      assertThat(application(secondApplication)).containsEntry("status", "APPLIED");
      verify(spiedApplicationService(), never()).expireUnansweredOfJob(eq(secondJob), any());
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] 잠겨서 뺀 공고를 다시 처리하는 동안 RETRY_EXPIRE_APPLICATIONS는 DB에 STARTED로 남아 서버가 꺼져도 재시작이 이 Step부터 돈다")
  void stepStaysStartedWhileRetrying() throws Exception {
    long heldJob = job("OPEN", TARGET.plusDays(5));
    ApplicationFixture.insert(jdbc, heldJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    List<String> statuses = new ArrayList<>();
    doAnswer(
            invocation -> {
              statuses.addAll(
                  jdbc.queryForList(
                      "SELECT STATUS FROM BATCH_STEP_EXECUTION WHERE STEP_NAME = 'RETRY_EXPIRE_APPLICATIONS'"
                          + " ORDER BY STEP_EXECUTION_ID DESC LIMIT 1",
                      String.class));
              return List.of();
            })
        .when(spiedApplicationService())
        .expireUnansweredOfJob(eq(heldJob), any());
    Connection holder = openLockHolder();
    try {
      lockJob(holder, heldJob);

      runAndWait(TARGET);

      assertThat(statuses).containsExactly("STARTED");
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[APP-07] 다시 처리할 때 공고는 잠갔지만 지원 행이 잠겨 있으면 그 지원은 APPLIED로 남고 RETRY_EXPIRE_APPLICATIONS와 Job은 FAILED다")
  void lockedApplicationInRetryIsLeftForNextRun() throws Exception {
    long heldJob = job("OPEN", TARGET.plusDays(5));
    long heldApplication =
        ApplicationFixture.insert(jdbc, heldJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    Connection holder = openLockHolder();
    try {
      lockJob(holder, heldJob);
      doAnswer(
              invocation -> {
                Object expired = invocation.callRealMethod();
                holder.rollback();
                lockApplication(holder, heldApplication);
                return expired;
              })
          .when(spiedApplicationService())
          .expireUnanswered(any());

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(retryStep(execution.getId()))
          .containsEntry("STATUS", "FAILED")
          .containsEntry("READ_COUNT", 0L)
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(expireStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("READ_COUNT", 1L)
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[APP-07] 다시 처리할 때 공고는 잠갔지만 지원 하나가 끝까지 잠겨 있으면 같은 공고의 다른 지원은 취소되고 그 지원만 APPLIED로 남으며 RETRY_EXPIRE_APPLICATIONS와 Job은 FAILED다")
  void lockedApplicationInRetryDoesNotHoldOthers(CapturedOutput output) throws Exception {
    long job = job("OPEN", TARGET.plusDays(5));
    long heldApplication =
        ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long freeApplication =
        ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED", DEADLINE_APPLIED_AT);
    Connection holder = openLockHolder();
    try {
      lockJob(holder, job);
      holdOnlyApplicationAfterFirstPass(holder, heldApplication);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(retryStep(execution.getId()))
          .containsEntry("STATUS", "FAILED")
          .containsEntry("READ_COUNT", 1L)
          .containsEntry("WRITE_COUNT", 1L);
      assertThat(expireStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("READ_COUNT", 2L)
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(application(freeApplication)).containsEntry("status", "CANCELED");
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
      assertThat(notificationCount(freeApplication)).isEqualTo(1);
      assertThat(notificationCount(heldApplication)).isZero();
      assertThat(output.getOut())
          .containsPattern(
              "WARN .*ApplicationService - 응답 기한 만료 지원 일부를 잠그지 못해 건너뜁니다\\. applicationIds=\\[%d\\]"
                  .formatted(heldApplication))
          .containsPattern(
              "응답 기한이 지난 지원이 잠겨 있어 취소하지 못했습니다\\. 다음 재실행에서 다시 처리합니다\\. jobPostIds=\\[%d\\]"
                  .formatted(job));
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] 다시 처리하다 잠기지 않은 지원만 취소하는 것도 잠금 예외로 끝나면 지원은 APPLIED로 남고 RETRY_EXPIRE_APPLICATIONS와 Job은 FAILED다")
  void lockFailureInFallbackFailsRetryStep() throws Exception {
    long heldJob = job("OPEN", TARGET.plusDays(5));
    long heldApplication =
        ApplicationFixture.insert(jdbc, heldJob, worker, "APPLIED", DEADLINE_APPLIED_AT);
    doAnswer(InvocationOnMock::callRealMethod)
        .doThrow(new CannotAcquireLockException("교착"))
        .when(spiedApplicationService())
        .expireUnanswered(any());
    Connection holder = openLockHolder();
    try {
      lockJob(holder, heldJob);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(retryStep(execution.getId()))
          .containsEntry("STATUS", "FAILED")
          .containsEntry("READ_COUNT", 0L)
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(expireStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[APP-07] 처음 처리할 때 지원 하나가 끝까지 잠겨 있으면 같은 공고의 다른 지원은 취소되고 그 지원만 APPLIED로 남으며 EXPIRE_APPLICATIONS는 COMPLETED라 AUTO_ATTENDANCE가 실행되고 RETRY_EXPIRE_APPLICATIONS만 FAILED다")
  void lockedApplicationDoesNotFailStep(CapturedOutput output) throws Exception {
    long job = job("OPEN", TARGET.plusDays(5));
    long heldApplication =
        ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long freeApplication =
        ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED", DEADLINE_APPLIED_AT);
    Connection holder = openLockHolder();
    try {
      lockApplication(holder, heldApplication);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(retryStep(execution.getId()))
          .containsEntry("STATUS", "FAILED")
          .containsEntry("READ_COUNT", 0L)
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(expireStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("READ_COUNT", 2L)
          .containsEntry("WRITE_COUNT", 1L);
      assertThat(BatchFixture.stepNames(jdbc, execution.getId())).contains("AUTO_ATTENDANCE");
      assertThat(application(freeApplication)).containsEntry("status", "CANCELED");
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
      assertThat(notificationCount(freeApplication)).isEqualTo(1);
      assertThat(notificationCount(heldApplication)).isZero();
      assertThat(output.getOut())
          .containsPattern(
              "WARN .*ApplicationService - 응답 기한 만료 지원 일부를 잠그지 못해 건너뜁니다\\. applicationIds=\\[%d\\]"
                  .formatted(heldApplication))
          .containsPattern(
              "응답 기한이 지난 지원이 잠겨 있어 취소하지 못했습니다\\. 다음 재실행에서 다시 처리합니다\\. jobPostIds=\\[%d\\]"
                  .formatted(job));
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[APP-07] 처음 처리할 때 묶음의 지원이 모두 잠겨 있으면 아무것도 취소하지 않고 EXPIRE_APPLICATIONS는 COMPLETED, RETRY_EXPIRE_APPLICATIONS와 Job은 FAILED다")
  void allLockedApplicationsDoNotFailStep() throws Exception {
    long heldApplication =
        ApplicationFixture.insert(
            jdbc, job("OPEN", TARGET.plusDays(5)), worker, "APPLIED", DEADLINE_APPLIED_AT);
    Connection holder = openLockHolder();
    try {
      lockApplication(holder, heldApplication);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(retryStep(execution.getId()))
          .containsEntry("STATUS", "FAILED")
          .containsEntry("READ_COUNT", 0L)
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(expireStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("READ_COUNT", 1L)
          .containsEntry("WRITE_COUNT", 0L);
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
      assertThat(notifications(worker)).isEmpty();
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[APP-07] 처음 처리할 때 잠겨서 뺀 지원은 잠금이 풀리면 같은 실행에서 다시 처리해 취소되고 지원마다 APPLICATION_EXPIRED가 한 건이다")
  void retriesSkippedApplicationInSameRun() throws Exception {
    long job = job("OPEN", TARGET.plusDays(5));
    long heldApplication =
        ApplicationFixture.insert(jdbc, job, worker, "APPLIED", DEADLINE_APPLIED_AT);
    long freeApplication =
        ApplicationFixture.insert(jdbc, job, otherWorker, "APPLIED", DEADLINE_APPLIED_AT);
    Connection holder = openLockHolder();
    try {
      lockApplication(holder, heldApplication);
      List<Object> firstExpired = new ArrayList<>();
      doAnswer(
              invocation -> {
                Object expired = invocation.callRealMethod();
                firstExpired.add(expired);
                holder.rollback();
                return expired;
              })
          .when(spiedApplicationService())
          .expireUnanswered(any());

      JobExecution execution = runAndWait(TARGET);

      assertThat(firstExpired).containsExactly(List.of(freeApplication));
      assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      assertThat(retryStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("READ_COUNT", 1L)
          .containsEntry("WRITE_COUNT", 1L);
      assertThat(expireStep(execution.getId()))
          .containsEntry("READ_COUNT", 2L)
          .containsEntry("WRITE_COUNT", 1L);
      assertThat(application(heldApplication)).containsEntry("status", "CANCELED");
      assertThat(notificationCount(heldApplication)).isEqualTo(1);
      assertThat(notificationCount(freeApplication)).isEqualTo(1);
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] 잠긴 지원이 남아 실패한 날짜를 자동 재실행하면 같은 JobInstance로 RETRY_EXPIRE_APPLICATIONS만 돌아 남은 지원을 취소하고 알림은 지원마다 한 건이다")
  void automaticRerunRunsOnlyRetryStep() throws Exception {
    long freeApplication = expirable(TARGET.plusDays(5), worker);
    long heldApplication = expirable(TARGET.plusDays(5), otherWorker);
    JobExecution failed = runWhileApplicationLocked(heldApplication);

    JobExecution rerun = runMissingAndFindLast(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(rerun.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(rerun.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, rerun.getId()))
        .containsExactly("RETRY_EXPIRE_APPLICATIONS");
    assertThat(application(heldApplication)).containsEntry("status", "CANCELED");
    assertThat(notificationCount(freeApplication)).isEqualTo(1);
    assertThat(notificationCount(heldApplication)).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-07] 첫 작업일이 targetDate 다음 날인 지원이 새벽 내내 잠겨 있었어도 다음 날 자동 실행은 실패한 날짜부터 이어 해 모집 마감보다 먼저 취소하고 만료 알림을 한 건 만든다")
  void nextDayRunNotifiesBeforeClosing() throws Exception {
    long heldApplication = expirable(TARGET.plusDays(2), worker);
    runWhileApplicationLocked(heldApplication);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution last = runMissingAndFindLast(TARGET.plusDays(1));

    assertThat(last.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(heldApplication))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(notificationCount(heldApplication)).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-07] 첫 작업일이 targetDate 다음 날인 지원이 다음 날 앞 날짜의 재처리까지 잠겨 있다가 풀리면 모집 마감이 취소하고 작업자는 만료 알림 없이 APPLICATION_RECRUITING_CLOSED를 한 건 받는다")
  void delayedExpiryIsNotifiedByCloseRecruiting() throws Exception {
    long heldApplication = expirable(TARGET.plusDays(2), worker);
    LocalDate nextTarget = TARGET.plusDays(1);
    Connection holder = openLockHolder();
    try {
      lockApplication(holder, heldApplication);
      JobExecution failed = runAndWait(TARGET);
      assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(application(heldApplication)).containsEntry("status", "APPLIED");
      doReturn(NEXT_DAY.instant()).when(clock).instant();
      doAnswer(
              invocation -> {
                holder.rollback();
                return invocation.callRealMethod();
              })
          .when(dailyBatchTasks)
          .closeRecruitingChunks(eq(nextTarget), anyInt());

      JobExecution last = runMissingAndFindLast(nextTarget);

      assertThat(last.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      assertThat(last.getJobParameters().getLocalDate(DailyBatchLauncher.TARGET_DATE))
          .isEqualTo(nextTarget);
      List<Long> executionIds = BatchFixture.executionIds(jdbc);
      assertThat(executionIds).hasSize(3);
      assertThat(retryStep(executionIds.get(1))).containsEntry("STATUS", "FAILED");
      assertThat(application(heldApplication))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
      assertThat(notifications(worker))
          .extracting(row -> row.get("type"), row -> row.get("application_id"))
          .containsExactly(tuple("APPLICATION_RECRUITING_CLOSED", heldApplication));
    } finally {
      rollbackAndClose(holder);
    }
  }

  private long expirable(LocalDate lastWorkDate, long applicant) {
    return ApplicationFixture.insert(
        jdbc, job("OPEN", lastWorkDate), applicant, "APPLIED", DEADLINE_APPLIED_AT);
  }

  private JobExecution runWhileApplicationLocked(long applicationId) throws SQLException {
    Connection holder = openLockHolder();
    try {
      lockApplication(holder, applicationId);
      return runAndWait(TARGET);
    } finally {
      rollbackAndClose(holder);
    }
  }

  private JobExecution runMissingAndFindLast(LocalDate lastDate) {
    launcher.runMissing(lastDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return jobRepository.getJobExecution(
        jdbc.queryForObject("SELECT MAX(JOB_EXECUTION_ID) FROM BATCH_JOB_EXECUTION", Long.class));
  }

  private int notificationCount(long applicationId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE type = 'APPLICATION_EXPIRED'"
            + " AND application_id = ?",
        Integer.class,
        applicationId);
  }

  private Connection openLockHolder() throws SQLException {
    Connection connection = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword());
    connection.setAutoCommit(false);
    return connection;
  }

  private void lockJob(Connection connection, long jobId) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT id FROM job_post WHERE id = ? FOR UPDATE")) {
      statement.setLong(1, jobId);
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).isTrue();
      }
    }
  }

  private void lockApplication(Connection connection, long applicationId) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT id FROM job_application WHERE id = ? FOR UPDATE")) {
      statement.setLong(1, applicationId);
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).isTrue();
      }
    }
  }

  private void holdOnlyApplicationAfterFirstPass(Connection holder, long applicationId) {
    doAnswer(
            invocation -> {
              Object expired = invocation.callRealMethod();
              holder.rollback();
              lockApplication(holder, applicationId);
              return expired;
            })
        .doAnswer(InvocationOnMock::callRealMethod)
        .when(spiedApplicationService())
        .expireUnanswered(any());
  }

  private void rollbackAndClose(Connection connection) {
    try {
      connection.rollback();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    } finally {
      try {
        connection.close();
      } catch (SQLException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private ApplicationService spiedApplicationService() {
    return AopTestUtils.getUltimateTargetObject(applicationService);
  }

  private long job(String status, LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, poster, status, CREATED_AT, List.of(firstWorkDate.minusDays(1), firstWorkDate));
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private Map<String, Object> application(long id) {
    return jdbc.queryForMap(
        "SELECT status, canceled_by, canceled_at, cancel_reason FROM job_application WHERE id = ?",
        id);
  }

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, job_post_id, application_id FROM notification WHERE member_id = ?"
            + " ORDER BY id",
        memberId);
  }

  private Map<String, Object> expireStep(long executionId) {
    return step(executionId, "EXPIRE_APPLICATIONS");
  }

  private Map<String, Object> retryStep(long executionId) {
    return step(executionId, "RETRY_EXPIRE_APPLICATIONS");
  }

  private Map<String, Object> step(long executionId, String name) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = ?",
        executionId,
        name);
  }
}
