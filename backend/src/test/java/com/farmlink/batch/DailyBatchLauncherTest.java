package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.batch.domain.BatchExecutionStatus;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchScheduler;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@ExtendWith(OutputCaptureExtension.class)
class DailyBatchLauncherTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate OTHER = LocalDate.of(2031, 3, 30);
  private static final int CONCURRENT_RUNS = 8;
  private static final List<String> ALL_STEPS =
      List.of(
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

  @Autowired DailyBatchLauncher launcher;
  @Autowired DailyBatchScheduler scheduler;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  private BatchFixture.Hold hold;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
  }

  @AfterEach
  void tearDown() {
    if (hold != null) {
      hold.release().countDown();
    }
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
  }

  @Test
  @DisplayName(
      "[BAT-01] 테스트 Step이 latch에서 멈춘 실행 중 Job이 있으면 다른 targetDate로 수동 실행해도 409 INVALID_STATE이고 새 JobExecution이 없다")
  void runningJobRejectsOtherDate() throws Exception {
    hold = BatchFixture.holdCloseRecruiting(dailyBatchTasks);
    BatchExecutionItem first = launcher.run(TARGET);
    assertThat(hold.awaitEntered()).isTrue();

    assertThatThrownBy(() -> launcher.run(OTHER))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).errorCode())
        .isEqualTo(ErrorCode.INVALID_STATE);
    assertThat(BatchFixture.executionIds(jdbc)).containsExactly(first.id());
  }

  @Test
  @DisplayName("[BAT-01] 실행 중 Job이 있으면 같은 targetDate로 수동 실행해도 409 INVALID_STATE다")
  void runningJobRejectsSameDate() throws Exception {
    hold = BatchFixture.holdCloseRecruiting(dailyBatchTasks);
    BatchExecutionItem first = launcher.run(TARGET);
    assertThat(hold.awaitEntered()).isTrue();

    assertThatThrownBy(() -> launcher.run(TARGET))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).errorCode())
        .isEqualTo(ErrorCode.INVALID_STATE);
    assertThat(BatchFixture.executionIds(jdbc)).containsExactly(first.id());
  }

  @Test
  @DisplayName(
      "[BAT-01] 실행 중 Job이 없을 때 8개 스레드가 서로 다른 targetDate로 동시에 수동 실행하면 1건만 시작되고 나머지 7건은 409 INVALID_STATE이며 JobExecution은 1건이다")
  void concurrentRunsStartOnlyOne() throws Exception {
    hold = BatchFixture.holdCloseRecruiting(dailyBatchTasks);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<String>> futures = new ArrayList<>();

    try (var executor = Executors.newFixedThreadPool(CONCURRENT_RUNS)) {
      for (int i = 0; i < CONCURRENT_RUNS; i++) {
        LocalDate targetDate = TARGET.minusDays(i);
        futures.add(
            executor.submit(() -> {
              start.await();
              return outcome(targetDate);
            }));
      }
      start.countDown();
    }
    List<String> outcomes = new ArrayList<>();
    for (Future<String> future : futures) {
      outcomes.add(future.get());
    }

    List<String> expected =
        new ArrayList<>(Collections.nCopies(CONCURRENT_RUNS - 1, "INVALID_STATE"));
    expected.add("STARTED");
    assertThat(outcomes).containsExactlyInAnyOrderElementsOf(expected);
    assertThat(BatchFixture.executionIds(jdbc)).hasSize(1);
  }

  @Test
  @DisplayName("[BAT-01] 실행 중 Job이 있을 때 스케줄 실행 메서드를 직접 부르면 예외 없이 WARN 로그가 남는다")
  void scheduledRunWhileRunningLogsWarn(CapturedOutput output) throws Exception {
    hold = BatchFixture.holdCloseRecruiting(dailyBatchTasks);
    BatchExecutionItem first = launcher.run(OTHER);
    assertThat(hold.awaitEntered()).isTrue();

    assertThatCode(() -> scheduler.runMissing()).doesNotThrowAnyException();

    assertThat(output.getOut())
        .containsPattern(
            "WARN .*DailyBatchScheduler - 실행 중인 일일 배치가 있어 스케줄 실행을 건너뜁니다\\. targetDate=2031-03-31");
    assertThat(BatchFixture.executionIds(jdbc)).containsExactly(first.id());
  }

  @Test
  @DisplayName("[BAT-01] 실행 이력이 없을 때 첫 실행의 Job 파라미터는 targetDate와 rerun = 0이다")
  void firstRunUsesRerunZero() {
    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    assertThat(item.targetDate()).isEqualTo(TARGET);
    assertThat(item.status()).isEqualTo(BatchExecutionStatus.STARTED);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution.getJobParameters().getLocalDate(DailyBatchLauncher.TARGET_DATE))
        .isEqualTo(TARGET);
    assertThat(execution.getJobParameters().getLong(DailyBatchLauncher.RERUN)).isZero();
  }

  @Test
  @DisplayName(
      "[BAT-01] 같은 targetDate의 마지막 실행이 COMPLETED면 다시 실행할 때 rerun이 1 늘어난 새 JobInstance가 생기고 모든 Step이 다시 돈다")
  void completedRunsAgainAsNewInstance() {
    JobExecution first = runAndWait(TARGET);
    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
    assertThat(second.getJobParameters().getLong(DailyBatchLauncher.RERUN)).isEqualTo(1L);
    assertThat(BatchFixture.stepNames(jdbc, second.getId())).containsExactlyElementsOf(ALL_STEPS);
  }

  @Test
  @DisplayName(
      "[BAT-01] COMPLETE_POSTS가 첫 실행에서 예외를 던져 FAILED면 같은 targetDate로 다시 실행할 때 같은 JobInstance로 재시작되어 COMPLETE_POSTS부터 돌아 COMPLETED가 된다")
  void failedRestartsFromFailedStep() {
    doThrow(new IllegalStateException("COMPLETE_POSTS 실패"))
        .doCallRealMethod()
        .when(dailyBatchTasks)
        .completePostsChunks(any(), anyInt());
    JobExecution first = runAndWait(TARGET);
    assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isEqualTo(first.getJobInstance().getId());
    assertThat(second.getJobParameters().getLong(DailyBatchLauncher.RERUN)).isZero();
    assertThat(BatchFixture.stepNames(jdbc, second.getId()))
        .containsExactly("COMPLETE_POSTS", "RETRY_EXPIRE_APPLICATIONS");
    verify(dailyBatchTasks, times(1)).closeRecruitingChunks(eq(TARGET), anyInt());
    verify(applicationService, times(1)).findAutoAttendTargets(TARGET);
  }

  @Test
  @DisplayName("[BAT-01] 같은 targetDate의 마지막 실행이 STOPPED면 다시 실행할 때 같은 파라미터로 재시작된다")
  void stoppedRestartsWithSameParameters() {
    JobExecution first = failAtCompletePostsThenMark(BatchStatus.STOPPED);

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isEqualTo(first.getJobInstance().getId());
    assertThat(second.getJobParameters()).isEqualTo(first.getJobParameters());
    assertThat(BatchFixture.stepNames(jdbc, second.getId()))
        .containsExactly("COMPLETE_POSTS", "RETRY_EXPIRE_APPLICATIONS");
  }

  @Test
  @DisplayName(
      "[BAT-01] 같은 targetDate의 마지막 실행이 ABANDONED면 다시 실행할 때 rerun이 1 늘어난 새 JobInstance가 처음 Step부터 돈다")
  void abandonedRunsAgainAsNewInstance() {
    JobExecution first = failAtCompletePostsThenMark(BatchStatus.ABANDONED);

    JobExecution second = runAndWait(TARGET);

    assertNewInstanceFromFirstStep(first, second);
  }

  @Test
  @DisplayName(
      "[BAT-01] 같은 targetDate의 마지막 실행이 UNKNOWN이면 다시 실행할 때 rerun이 1 늘어난 새 JobInstance가 처음 Step부터 돈다")
  void unknownRunsAgainAsNewInstance() {
    JobExecution first = failAtCompletePostsThenMark(BatchStatus.UNKNOWN);

    JobExecution second = runAndWait(TARGET);

    assertNewInstanceFromFirstStep(first, second);
  }

  @Test
  @DisplayName(
      "[BAT-01] Tasklet Step 하나가 예외를 던지면 그 Step과 Job이 FAILED이고 그 사슬의 남은 Step을 뺀 나머지는 모두 돈다")
  void failingStepStopsJob() {
    doThrow(new IllegalStateException("COMPLETE_POSTS 실패"))
        .when(dailyBatchTasks)
        .completePostsChunks(any(), anyInt());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .containsExactlyElementsOf(
            ALL_STEPS.stream().filter(name -> !name.equals("RETRY_EXPIRE_APPLICATIONS")).toList());
    assertThat(stepStatuses(execution.getId()))
        .containsExactly(
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "FAILED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED",
            "COMPLETED");
    verify(gradeService, atLeastOnce()).findRecalculateTargets(any(), anyLong(), anyInt());
  }

  @Test
  @DisplayName(
      "[BAT-01] 실행 1건이 끝나면 MySQL의 BATCH_JOB_EXECUTION에 1행, BATCH_STEP_EXECUTION에 16행이 있다(JobRepository가 JDBC)")
  void jobRepositoryWritesToMysql() {
    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(count("BATCH_JOB_EXECUTION")).isEqualTo(1);
    assertThat(count("BATCH_STEP_EXECUTION")).isEqualTo(16);
  }

  @Test
  @DisplayName("[BAT-01] 실패한 Job은 기준일과 COMPLETED가 아닌 Step 이름을 ERROR 로그 한 줄로 남긴다")
  void failedJobLogsErrorWithTargetDateAndStep(CapturedOutput output) {
    doThrow(new IllegalStateException("COMPLETE_POSTS 실패"))
        .when(dailyBatchTasks)
        .completePostsChunks(any(), anyInt());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(output.getOut())
        .containsPattern(
            "ERROR .*DailyJobExecutionListener - 일일 배치가 완료되지 않았습니다\\."
                + " targetDate=2031-03-31, steps=\\[COMPLETE_POSTS\\]");
  }

  @Test
  @DisplayName("[BAT-01] 실행 이력이 하나도 없으면 빠진 날짜 채우기는 어제만 시작하고 COMPLETED가 된다")
  void runMissingStartsOnlyYesterdayWithoutHistory() {
    assertThat(launcher.runMissing(TARGET)).containsExactly(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    assertThat(BatchFixture.executionIds(jdbc)).hasSize(1);
    JobExecution execution = lastExecution();
    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(execution.getJobParameters().getLocalDate(DailyBatchLauncher.TARGET_DATE))
        .isEqualTo(TARGET);
  }

  @Test
  @DisplayName("[BAT-01] 빠진 날짜 채우기는 마지막 실행이 COMPLETED인 날짜를 시작하지 않는다")
  void runMissingSkipsCompleted() {
    JobExecution completed = runAndWait(TARGET);
    assertThat(completed.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    List<Long> before = BatchFixture.executionIds(jdbc);

    assertThat(launcher.runMissing(TARGET)).isEmpty();

    assertThat(BatchFixture.executionIds(jdbc)).isEqualTo(before);
  }

  @Test
  @DisplayName("[BAT-01] 빠진 날짜 채우기는 다른 일일 배치가 실행 중이면 409 INVALID_STATE이고 아무 날짜도 시작하지 않는다")
  void runMissingRejectsWhileRunning() throws Exception {
    hold = BatchFixture.holdCloseRecruiting(dailyBatchTasks);
    BatchExecutionItem first = launcher.run(OTHER);
    assertThat(hold.awaitEntered()).isTrue();

    assertThatThrownBy(() -> launcher.runMissing(TARGET))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).errorCode())
        .isEqualTo(ErrorCode.INVALID_STATE);
    assertThat(BatchFixture.executionIds(jdbc)).containsExactly(first.id());
  }

  @Test
  @DisplayName("[BAT-01] 스케줄 실행은 어제 날짜의 마지막 실행이 FAILED면 같은 JobInstance로 다시 돌려 COMPLETED가 된다")
  void retryRunsFailedExecutionOnSameInstance() {
    doThrow(new IllegalStateException("COMPLETE_POSTS 실패"))
        .doCallRealMethod()
        .when(dailyBatchTasks)
        .completePostsChunks(any(), anyInt());
    JobExecution failed = runAndWait(TARGET);
    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);

    scheduler.runMissing();
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution retried = lastExecution();

    assertThat(retried.getId()).isNotEqualTo(failed.getId());
    assertThat(retried.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(retried.getStatus()).isEqualTo(BatchStatus.COMPLETED);
  }

  @Test
  @DisplayName("[BAT-01] 스케줄 실행은 어제 날짜의 실행이 없으면 어제 날짜로 시작한다")
  void retryRunsWhenThereIsNoExecution() {
    scheduler.runMissing();
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    assertThat(BatchFixture.executionIds(jdbc)).hasSize(1);
    JobExecution execution = lastExecution();
    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(execution.getJobParameters().getLocalDate(DailyBatchLauncher.TARGET_DATE))
        .isEqualTo(TARGET);
  }

  @Test
  @DisplayName("[BAT-01] 스케줄 실행은 어제 날짜의 마지막 실행이 COMPLETED면 새 실행을 만들지 않는다")
  void retryDoesNothingWhenCompleted() {
    JobExecution completed = runAndWait(TARGET);
    assertThat(completed.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    List<Long> before = BatchFixture.executionIds(jdbc);

    scheduler.runMissing();

    assertThat(BatchFixture.executionIds(jdbc)).isEqualTo(before);
  }

  @Test
  @DisplayName("[BAT-01] 스케줄 실행은 그저께가 FAILED면 그저께를 같은 JobInstance로 먼저 다시 돌리고 어제를 그 뒤에 돌린다")
  void runMissingRestartsEarlierFailureFirst() {
    doThrow(new IllegalStateException("COMPLETE_POSTS 실패"))
        .doCallRealMethod()
        .when(dailyBatchTasks)
        .completePostsChunks(any(), anyInt());
    JobExecution failedOther = runAndWait(OTHER);
    assertThat(failedOther.getStatus()).isEqualTo(BatchStatus.FAILED);

    scheduler.runMissing();
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    List<JobExecution> started =
        BatchFixture.executionIds(jdbc).stream()
            .filter(id -> id > failedOther.getId())
            .map(jobRepository::getJobExecution)
            .toList();
    assertThat(started)
        .extracting(e -> e.getJobParameters().getLocalDate(DailyBatchLauncher.TARGET_DATE))
        .containsExactly(OTHER, TARGET);
    assertThat(started).allMatch(e -> e.getStatus() == BatchStatus.COMPLETED);
    assertThat(started.getFirst().getJobInstance().getId())
        .isEqualTo(failedOther.getJobInstance().getId());
  }

  @Test
  @DisplayName("[BAT-01] 어제 실행이 도는 중에 빠진 날짜 채우기를 부르면 409 INVALID_STATE이고, 그 앞의 빠진 날짜도 시작하지 않는다")
  void runMissingStartsNothingWhileRunning() throws Exception {
    assertThat(runAndWait(TARGET.minusDays(2)).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    hold = BatchFixture.holdCloseRecruiting(dailyBatchTasks);
    BatchExecutionItem running = launcher.run(TARGET);
    assertThat(hold.awaitEntered()).isTrue();
    List<Long> before = BatchFixture.executionIds(jdbc);

    assertThatThrownBy(() -> launcher.runMissing(TARGET))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).errorCode())
        .isEqualTo(ErrorCode.INVALID_STATE);
    assertThat(BatchFixture.executionIds(jdbc)).isEqualTo(before).contains(running.id());
  }

  @Test
  @DisplayName("[BAT-01] 처음 실행한 기준일 뒤로 빠진 날짜를 앞 날짜부터 차례로 시작하고 모두 COMPLETED가 된다")
  void runMissingFillsDatesInOrder() {
    LocalDate first = TARGET.minusDays(3);
    assertThat(runAndWait(first).getStatus()).isEqualTo(BatchStatus.COMPLETED);

    assertThat(launcher.runMissing(TARGET))
        .containsExactly(TARGET.minusDays(2), TARGET.minusDays(1), TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    List<JobExecution> executions =
        BatchFixture.executionIds(jdbc).stream().map(jobRepository::getJobExecution).toList();
    assertThat(executions)
        .extracting(e -> e.getJobParameters().getLocalDate(DailyBatchLauncher.TARGET_DATE))
        .containsExactly(first, TARGET.minusDays(2), TARGET.minusDays(1), TARGET);
    assertThat(executions).allMatch(e -> e.getStatus() == BatchStatus.COMPLETED);
    assertThat(executions)
        .extracting(JobExecution::getStartTime)
        .isSortedAccordingTo(Comparator.naturalOrder());
  }

  @Test
  @DisplayName("[BAT-01] 처음 실행한 기준일이 일주일보다 앞서면 빠진 날짜 채우기는 어제까지 7일만 본다")
  void runMissingLooksBackSevenDays() {
    assertThat(runAndWait(TARGET.minusDays(10)).getStatus()).isEqualTo(BatchStatus.COMPLETED);

    assertThat(launcher.runMissing(TARGET))
        .containsExactly(
            TARGET.minusDays(6),
            TARGET.minusDays(5),
            TARGET.minusDays(4),
            TARGET.minusDays(3),
            TARGET.minusDays(2),
            TARGET.minusDays(1),
            TARGET);
  }

  private JobExecution lastExecution() {
    List<Long> ids = BatchFixture.executionIds(jdbc);
    JobExecution execution = jobRepository.getJobExecution(ids.getLast());
    assertThat(execution).isNotNull();
    return execution;
  }

  private int executionsFor(LocalDate targetDate) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM BATCH_JOB_EXECUTION E"
            + " JOIN BATCH_JOB_EXECUTION_PARAMS P ON P.JOB_EXECUTION_ID = E.JOB_EXECUTION_ID"
            + " AND P.PARAMETER_NAME = 'targetDate' WHERE P.PARAMETER_VALUE = ?",
        Integer.class,
        targetDate.toString());
  }

  private void assertNewInstanceFromFirstStep(JobExecution first, JobExecution second) {
    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
    assertThat(second.getJobParameters().getLong(DailyBatchLauncher.RERUN)).isEqualTo(1L);
    assertThat(second.getJobParameters().getLocalDate(DailyBatchLauncher.TARGET_DATE))
        .isEqualTo(TARGET);
    assertThat(BatchFixture.stepNames(jdbc, second.getId())).containsExactlyElementsOf(ALL_STEPS);
  }

  private JobExecution failAtCompletePostsThenMark(BatchStatus status) {
    doThrow(new IllegalStateException("COMPLETE_POSTS 실패"))
        .doCallRealMethod()
        .when(dailyBatchTasks)
        .completePostsChunks(any(), anyInt());
    JobExecution first = runAndWait(TARGET);
    assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
    first.setStatus(status);
    jobRepository.update(first);
    assertThat(jobRepository.getJobExecution(first.getId()).getStatus()).isEqualTo(status);
    return first;
  }

  private String outcome(LocalDate targetDate) {
    try {
      launcher.run(targetDate);
      return "STARTED";
    } catch (BusinessException e) {
      return e.errorCode().name();
    } catch (RuntimeException e) {
      DeadlockWatch.record(e);
      return e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private List<String> stepStatuses(long executionId) {
    return jdbc.queryForList(
        "SELECT STATUS FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID = ?"
            + " ORDER BY STEP_EXECUTION_ID",
        String.class,
        executionId);
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }
}
