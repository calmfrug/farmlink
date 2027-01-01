package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.config.DailyJobConfig;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(OutputCaptureExtension.class)
class AutoAttendanceBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-04-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate DUE_LAST = LocalDate.of(2031, 3, 28);
  private static final List<LocalDate> DUE_DAYS =
      List.of(DUE_LAST.minusDays(2), DUE_LAST.minusDays(1), DUE_LAST);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final int DAILY_WAGE = 120000;
  private static final int CHUNK = DailyJobConfig.AUTO_ATTENDANCE_CHUNK_SIZE;

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;

  private final JdbcTemplate other =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), dbUsername(), dbPassword()));

  private long poster;
  private int workerSeq;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "aab-poster@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(spiedApplicationService());
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'aab-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 마지막 작업일 + 3일 = targetDate인 ACCEPTED 지원의 PENDING 근무 3일은 배치 실행 뒤 모두 ATTENDED(checked_by SYSTEM, checked_at 기록)이고 지원은 COMPLETED, finished_at은 Clock 시각이다")
  void dueApplicationIsAttendedAndCompleted() {
    long application = accepted(DUE_DAYS);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(schedules(application))
        .hasSize(3)
        .allSatisfy(s ->
            assertThat(s)
                .containsEntry("attendance", "ATTENDED")
                .containsEntry("checked_by", "SYSTEM")
                .containsEntry("checked_at", NOW));
    assertThat(application(application))
        .containsEntry("status", "COMPLETED")
        .containsEntry("finished_at", NOW);
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 마지막 작업일 + 3일 = targetDate인 지원은 배치 실행 뒤 UNPAID 정산 1건이 생기고 amount = 일당 × 3이다")
  void dueApplicationGetsSettlement() {
    long application = accepted(DUE_DAYS);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(settlements(application))
        .singleElement()
        .satisfies(s ->
            assertThat(s)
                .containsEntry("status", "UNPAID")
                .containsEntry("work_days", 3)
                .containsEntry("amount", DAILY_WAGE * 3));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 마지막 작업일 + 3일 = targetDate + 1인 지원은 근무가 하루든, 앞날만 targetDate - 3일인 이틀이든 대상으로 읽히지 않아 배치 실행 뒤 skip 수 0이고 근무와 지원이 바뀌지 않는다")
  void notYetDueApplicationIsUnchanged() {
    long due = accepted(DUE_DAYS);
    long notYet = accepted(List.of(DUE_LAST.plusDays(1)));
    long notYetSpanning = accepted(List.of(DUE_LAST, DUE_LAST.plusDays(1)));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(execution.getId()))
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_SKIP_COUNT", 0L);
    assertThat(applicationService.findAutoAttendTargets(TARGET)).isEmpty();
    assertThat(application(due)).containsEntry("status", "COMPLETED");
    assertThat(application(notYetSpanning))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("finished_at", null);
    assertThat(schedules(notYetSpanning))
        .hasSize(2)
        .allSatisfy(s ->
            assertThat(s)
                .containsEntry("attendance", "PENDING")
                .containsEntry("checked_by", null)
                .containsEntry("checked_at", null));
    assertThat(settlements(notYetSpanning)).isEmpty();
    assertThat(application(notYet))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("finished_at", null);
    assertThat(schedules(notYet))
        .singleElement()
        .satisfies(s ->
            assertThat(s)
                .containsEntry("attendance", "PENDING")
                .containsEntry("checked_by", null)
                .containsEntry("checked_at", null));
    assertThat(settlements(notYet)).isEmpty();
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 구인자가 1일은 ATTENDED, 1일은 NO_SHOW로 처리하고 1일은 PENDING인 지원은 배치 실행 뒤 NO_SHOW는 그대로, PENDING만 ATTENDED(SYSTEM), 지원은 COMPLETED, 정산 work_days는 2다")
  void onlyPendingIsAttended() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, DUE_DAYS);
    WorkScheduleFixture.attended(jdbc, application, worker, DUE_DAYS.get(0), "POSTER");
    WorkScheduleFixture.noShow(jdbc, application, worker, DUE_DAYS.get(1));
    WorkScheduleFixture.pending(jdbc, application, worker, DUE_DAYS.get(2));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    List<Map<String, Object>> schedules = schedules(application);
    assertThat(schedules.get(0))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", "POSTER");
    assertThat(schedules.get(1))
        .containsEntry("attendance", "NO_SHOW")
        .containsEntry("checked_by", "POSTER");
    assertThat(schedules.get(2))
        .containsEntry("attendance", "ATTENDED")
        .containsEntry("checked_by", "SYSTEM")
        .containsEntry("checked_at", NOW);
    assertThat(application(application)).containsEntry("status", "COMPLETED");
    assertThat(settlements(application))
        .singleElement()
        .satisfies(s -> assertThat(s).containsEntry("work_days", 2));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 구인자가 앞의 날을 모두 NO_SHOW로 처리하고 마지막 날이 PENDING인 지원은 배치 실행 뒤 COMPLETED이고 정산 work_days는 1이다")
  void lastPendingAfterNoShowsCompletes() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, DUE_DAYS);
    WorkScheduleFixture.noShow(jdbc, application, worker, DUE_DAYS.get(0));
    WorkScheduleFixture.noShow(jdbc, application, worker, DUE_DAYS.get(1));
    WorkScheduleFixture.pending(jdbc, application, worker, DUE_DAYS.get(2));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(application)).containsEntry("status", "COMPLETED");
    assertThat(settlements(application))
        .singleElement()
        .satisfies(s -> assertThat(s).containsEntry("work_days", 1));
  }

  @Test
  @DisplayName("[BAT-01] 날짜 조건은 맞지만 CANCELED·COMPLETED인 지원은 findAutoAttendTargets 결과에 없다")
  void canceledAndCompletedAreNotTargets() {
    long due = accepted(DUE_DAYS);
    long canceled = accepted(DUE_DAYS);
    long completed = accepted(DUE_DAYS);
    jdbc.update(
        "UPDATE job_application SET status = 'CANCELED', canceled_by = 'APPLICANT' WHERE id = ?",
        canceled);
    jdbc.update("UPDATE job_application SET status = 'COMPLETED' WHERE id = ?", completed);

    List<Long> targets = applicationService.findAutoAttendTargets(TARGET);

    assertThat(targets).containsExactly(due);
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 2건 묶음에서 autoAttend가 PessimisticLockingFailureException을 던지면 묶음이 롤백되고 Spring Batch가 한 건씩 새 트랜잭션으로 다시 처리해 모두 COMPLETED, 지원마다 정산 1건, WRITE_SKIP_COUNT 0, WRITE_COUNT는 대상 수다")
  void pessimisticLockFailureOnBundleIsRetriedOneByOne() {
    long first = accepted(DUE_DAYS);
    long second = accepted(DUE_DAYS);
    List<Integer> callSizes = new CopyOnWriteArrayList<>();
    doAnswer(
            invocation -> {
              List<Long> ids = invocation.getArgument(0);
              callSizes.add(ids.size());
              Object result = invocation.callRealMethod();
              if (ids.size() >= 2) {
                throw new PessimisticLockingFailureException("묶음 잠금 예외");
              }
              return result;
            })
        .when(spiedApplicationService())
        .autoAttend(anyList(), any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(callSizes).containsExactlyInAnyOrder(2, 1, 1);
    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("WRITE_SKIP_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 2L);
    for (long application : List.of(first, second)) {
      assertThat(application(application)).containsEntry("status", "COMPLETED");
      assertThat(settlements(application)).hasSize(1);
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 3건 중 1건에서 autoAttend가 BusinessException을 던지면 나머지 2건은 COMPLETED, Step은 COMPLETED, skip 수 1이고 그 지원 id와 오류 코드가 WARN 로그에 남는다")
  void businessExceptionIsSkippedAndLogged(CapturedOutput output) {
    long first = accepted(DUE_DAYS);
    long skipped = accepted(DUE_DAYS);
    long third = accepted(DUE_DAYS);
    doAnswer(
            invocation -> {
              List<Long> ids = invocation.getArgument(0);
              if (ids.contains(skipped)) {
                throw new BusinessException(ErrorCode.INVALID_STATE);
              }
              return invocation.callRealMethod();
            })
        .when(spiedApplicationService())
        .autoAttend(anyList(), any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("WRITE_SKIP_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 2L);
    assertThat(application(first)).containsEntry("status", "COMPLETED");
    assertThat(application(third)).containsEntry("status", "COMPLETED");
    assertThat(application(skipped)).containsEntry("status", "ACCEPTED");
    assertThat(output.getOut())
        .containsPattern(
            "WARN .*AutoAttendanceSkipListener - 자동 출근을 건너뜁니다\\. applicationId=%d, code=INVALID_STATE"
                .formatted(skipped));
  }

  @Test
  @DisplayName(
      "[BAT-01] skip 한도 100건보다 1건 많은 BusinessException이 나면 AUTO_ATTENDANCE와 Job이 FAILED이고 COMPLETE_POSTS는 돌지 않으며 GRADE부터는 돈다")
  void skipLimitExceededFailsJob() {
    List<Long> targets = LongStream.rangeClosed(1, 101).boxed().toList();
    doReturn(targets).when(spiedApplicationService()).findAutoAttendTargets(TARGET);
    doThrow(new BusinessException(ErrorCode.INVALID_STATE))
        .when(spiedApplicationService())
        .autoAttend(anyList(), any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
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
    assertThat(step(execution.getId())).containsEntry("STATUS", "FAILED");
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 3건 중 두 번째에서 DataAccessException이 나면 skip 없이 그 묶음 전체를 롤백하고 Step이 FAILED이며 세 건 모두 ACCEPTED, 정산 0건이다")
  void dataAccessExceptionFailsStepAndRollsBackWholeChunk() {
    long first = accepted(DUE_DAYS);
    long failing = accepted(DUE_DAYS);
    long third = accepted(DUE_DAYS);
    failAfterRealWork(failing);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(step(execution.getId()))
        .containsEntry("STATUS", "FAILED")
        .containsEntry("WRITE_SKIP_COUNT", 0L)
        .containsEntry("PROCESS_SKIP_COUNT", 0L)
        .containsEntry("READ_SKIP_COUNT", 0L);
    assertThat(application(first))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("finished_at", null);
    assertThat(application(failing))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("finished_at", null);
    assertThat(schedules(failing))
        .hasSize(3)
        .allSatisfy(s -> assertThat(s).containsEntry("attendance", "PENDING"));
    assertThat(application(third)).containsEntry("status", "ACCEPTED");
    assertThat(settlements(first)).isEmpty();
    assertThat(settlements(failing)).isEmpty();
    assertThat(settlements(third)).isEmpty();
  }

  @Test
  @DisplayName(
      "[BAT-01] DataAccessException 실패 뒤 테스트 빈을 정상으로 돌리고 같은 targetDate로 다시 실행하면 재시작한 reader가 대상 3건을 다시 조회해 모두 처리하고 지원마다 정산은 1건이다")
  void restartProcessesAllTargets() {
    long first = accepted(DUE_DAYS);
    long failing = accepted(DUE_DAYS);
    long third = accepted(DUE_DAYS);
    failAfterRealWork(failing);
    JobExecution failed = runAndWait(TARGET);
    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    Mockito.reset(spiedApplicationService());

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId())).startsWith("AUTO_ATTENDANCE");
    assertThat(step(restarted.getId()))
        .containsEntry("READ_COUNT", 3L)
        .containsEntry("WRITE_COUNT", 3L);
    for (long application : List.of(first, failing, third)) {
      assertThat(application(application)).containsEntry("status", "COMPLETED");
      assertThat(settlements(application)).hasSize(1);
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상이 청크 크기보다 많고 둘째 청크에서 DataAccessException이 나면 첫 묶음은 커밋된 채 남고 둘째 묶음 1건만 롤백되어 Step이 FAILED다")
  void firstChunkStaysCommittedWhenSecondChunkFails() {
    List<Long> applications =
        LongStream.rangeClosed(0, CHUNK).mapToObj(i -> accepted(DUE_DAYS)).toList();
    long failing = applications.get(CHUNK);
    failAfterRealWork(failing);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(step(execution.getId())).containsEntry("STATUS", "FAILED");
    for (int i = 0; i < CHUNK; i++) {
      long application = applications.get(i);
      assertThat(application(application)).containsEntry("status", "COMPLETED");
      assertThat(settlements(application)).hasSize(1);
    }
    assertThat(application(failing)).containsEntry("status", "ACCEPTED");
    assertThat(settlements(failing)).isEmpty();
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 조회 뒤 한 지원이 CANCELED로 바뀌면 배치는 그 건만 skip 1로 건너뛰고 나머지 지원은 COMPLETED이며 정산은 나머지 1건만 생긴다")
  void canceledTargetAfterReadIsSkipped() {
    long canceled = accepted(DUE_DAYS);
    long remaining = accepted(DUE_DAYS);
    doAnswer(
            invocation -> {
              List<Long> targets =
                  invocation.callRealMethod() instanceof List<?> list
                      ? list.stream().map(Long.class::cast).toList()
                      : List.of();
              other.update(
                  "UPDATE job_application SET status = 'CANCELED', canceled_by = 'APPLICANT'"
                      + " WHERE id = ?",
                  canceled);
              return targets;
            })
        .when(spiedApplicationService())
        .findAutoAttendTargets(TARGET);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("WRITE_SKIP_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
    assertThat(application(canceled)).containsEntry("status", "CANCELED");
    assertThat(application(remaining)).containsEntry("status", "COMPLETED");
    assertThat(settlements(canceled)).isEmpty();
    assertThat(settlements(remaining)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[BAT-01] 한 번 COMPLETED된 targetDate로 다음 날 다시 실행하면 AUTO_ATTENDANCE readCount는 0이고 근무·정산 행 수와 처리 시각이 그대로다")
  void rerunAfterCompletedChangesNothing() {
    long application = accepted(DUE_DAYS);
    JobExecution first = runAndWait(TARGET);
    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    List<Map<String, Object>> schedulesBefore = schedules(application);
    List<Map<String, Object>> settlementsBefore = settlements(application);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
    assertThat(step(second.getId())).containsEntry("READ_COUNT", 0L);
    assertThat(schedules(application)).hasSize(3).isEqualTo(schedulesBefore);
    assertThat(settlements(application)).hasSize(1).isEqualTo(settlementsBefore);
    assertThat(application(application)).containsEntry("finished_at", NOW);
  }

  @Test
  @DisplayName(
      "[BAT-01] 대상 하나의 작업자 member 행이 잠겨 있으면 그 지원만 건너뛰고 다른 지원은 처리되며 Step은 COMPLETED다. 잠금이 풀린 뒤 다시 실행하면 그 지원도 처리되고 정산은 한 건이다")
  void lockedWorkerMemberIsSkippedAndProcessedAfterLockReleased(CapturedOutput output)
      throws Exception {
    long first = accepted(DUE_DAYS);
    long locked = accepted(DUE_DAYS);
    long lockedWorker =
        jdbc.queryForObject(
            "SELECT applicant_id FROM job_application WHERE id = ?", Long.class, locked);
    jdbc.update("UPDATE member SET phone = NULL WHERE id = ?", lockedWorker);
    Connection holder = openLockHolder();
    try {
      lockMember(holder, lockedWorker);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      assertThat(step(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("WRITE_SKIP_COUNT", 1L)
          .containsEntry("WRITE_COUNT", 1L);
      assertThat(application(first)).containsEntry("status", "COMPLETED");
      assertThat(application(locked)).containsEntry("status", "ACCEPTED");
      assertThat(settlements(first)).hasSize(1);
      assertThat(settlements(locked)).isEmpty();
      assertThat(output.getOut())
          .containsPattern(
              "WARN .*DailyJobExecutionListener - 일 배치 Step에서 건너뛴 항목이 있습니다\\. step=AUTO_ATTENDANCE, skipCount=1");
    } finally {
      rollbackAndClose(holder);
    }
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution retried = runAndWait(TARGET);

    assertThat(retried.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    for (long application : List.of(first, locked)) {
      assertThat(application(application)).containsEntry("status", "COMPLETED");
      assertThat(settlements(application)).hasSize(1);
    }
  }

  @Test
  @DisplayName(
      "[BAT-01] AUTO_ATTENDANCE가 실패하면 ATTENDANCE_NOTICE와 COMPLETE_POSTS는 돌지 않고 GRADE부터는 돈다. 재시작하면 AUTO_ATTENDANCE, ATTENDANCE_NOTICE, COMPLETE_POSTS, RETRY_EXPIRE_APPLICATIONS만 돈다")
  void autoAttendanceFailureSkipsRemainingFirstGroupAndRestartRunsThem() {
    long application = accepted(DUE_DAYS);
    doThrow(new IllegalStateException("자동 출근 실패"))
        .doCallRealMethod()
        .when(spiedApplicationService())
        .autoAttend(anyList(), any());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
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
    assertThat(application(application)).containsEntry("status", "ACCEPTED");

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId()))
        .containsExactly(
            "AUTO_ATTENDANCE", "ATTENDANCE_NOTICE", "COMPLETE_POSTS", "RETRY_EXPIRE_APPLICATIONS");
  }

  private Connection openLockHolder() throws SQLException {
    Connection connection = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword());
    connection.setAutoCommit(false);
    return connection;
  }

  private void lockMember(Connection connection, long memberId) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT id FROM member WHERE id = ? FOR UPDATE")) {
      statement.setLong(1, memberId);
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).isTrue();
      }
    }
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

  private void failAfterRealWork(long applicationId) {
    doAnswer(
            invocation -> {
              List<Long> ids = invocation.getArgument(0);
              if (ids.contains(applicationId)) {
                invocation.callRealMethod();
                throw new DataAccessResourceFailureException("자동 출근 DB 오류");
              }
              return invocation.callRealMethod();
            })
        .when(spiedApplicationService())
        .autoAttend(anyList(), any());
  }

  private ApplicationService spiedApplicationService() {
    return AopTestUtils.getUltimateTargetObject(applicationService);
  }

  private long worker() {
    workerSeq++;
    return MemberFixture.insert(
        jdbc, passwordEncoder, "aab-worker" + workerSeq + "@farm.com", "USER", "ACTIVE");
  }

  private long accepted(List<LocalDate> workDates) {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, workDates);
    for (LocalDate date : workDates) {
      WorkScheduleFixture.pending(jdbc, application, worker, date);
    }
    return application;
  }

  private long acceptedWithoutSchedules(long worker, List<LocalDate> workDates) {
    long job = JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, workDates);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", job);
    return ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private Map<String, Object> application(long id) {
    return jdbc.queryForMap("SELECT status, finished_at FROM job_application WHERE id = ?", id);
  }

  private List<Map<String, Object>> schedules(long applicationId) {
    return jdbc.queryForList(
        "SELECT id, work_date, attendance, checked_by, checked_at FROM work_schedule"
            + " WHERE application_id = ? ORDER BY work_date",
        applicationId);
  }

  private List<Map<String, Object>> settlements(long applicationId) {
    return jdbc.queryForList(
        "SELECT id, status, work_days, amount, created_at FROM settlement WHERE application_id = ?",
        applicationId);
  }

  private Map<String, Object> step(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT, READ_SKIP_COUNT, PROCESS_SKIP_COUNT,"
            + " WRITE_SKIP_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'AUTO_ATTENDANCE'",
        executionId);
  }
}
