package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.BatchStartupCleaner;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@ExtendWith(OutputCaptureExtension.class)
class BatchStartupCleanerTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime CLEANED_AT = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);

  @Autowired BatchStartupCleaner cleaner;
  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
  }

  @AfterEach
  void tearDown() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
  }

  @Test
  @DisplayName(
      "[BAT-01] JobRepository에 STARTED·STARTING·STOPPING 실행과 STARTED Step 실행이 있으면 기동 시 정리 뒤 모두 FAILED이고 종료 시각이 Clock의 지금이다")
  void cleanupFailsRunningExecutions(CapturedOutput output) {
    JobExecution starting = execution(LocalDate.of(2031, 3, 29), BatchStatus.STARTING);
    JobExecution started = execution(LocalDate.of(2031, 3, 30), BatchStatus.STARTED);
    StepExecution step = startedStep(started);
    JobExecution stopping = execution(TARGET, BatchStatus.STOPPING);

    cleaner.afterSingletonsInstantiated();

    for (JobExecution execution : List.of(starting, started, stopping)) {
      JobExecution cleaned = jobRepository.getJobExecution(execution.getId());
      assertThat(cleaned.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(cleaned.getEndTime()).isEqualTo(CLEANED_AT);
    }
    StepExecution cleanedStep = jobRepository.getStepExecution(step.getId());
    assertThat(cleanedStep.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(cleanedStep.getEndTime()).isEqualTo(CLEANED_AT);
    assertThat(output.getOut())
        .containsPattern(
            "ERROR .*BatchStartupCleaner - 일일 배치가 완료되지 않았습니다\\. targetDate=2031-03-30, steps=\\[CLOSE_RECRUITING\\]");
  }

  @Test
  @DisplayName("[BAT-01] 기동 시 정리로 FAILED가 된 실행은 같은 targetDate로 실행하면 같은 파라미터로 재시작된다")
  void cleanedExecutionRestarts() {
    JobExecution stale = execution(TARGET, BatchStatus.STARTED);
    startedStep(stale);
    cleaner.afterSingletonsInstantiated();

    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    JobExecution restarted = jobRepository.getJobExecution(item.id());
    assertThat(item.targetDate()).isEqualTo(TARGET);
    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(stale.getJobInstance().getId());
    assertThat(restarted.getJobParameters()).isEqualTo(stale.getJobParameters());
  }

  @Test
  @DisplayName(
      "[BAT-01] STARTED 실행에 UNKNOWN Step이 있으면 정리 뒤 실행은 UNKNOWN이고, 같은 targetDate로 다시 돌리면 새 JobInstance로 COMPLETED가 된다")
  void cleanupMarksExecutionWithUnknownStepUnknownAndRerunsNewInstance(CapturedOutput output) {
    JobExecution stale = execution(TARGET, BatchStatus.STARTED);
    StepExecution unknown = step(stale, "COLLECT_WEATHER", BatchStatus.UNKNOWN);

    cleaner.afterSingletonsInstantiated();

    JobExecution cleaned = jobRepository.getJobExecution(stale.getId());
    assertThat(cleaned.getStatus()).isEqualTo(BatchStatus.UNKNOWN);
    assertThat(cleaned.getEndTime()).isEqualTo(CLEANED_AT);
    assertThat(jobRepository.getStepExecution(unknown.getId()).getStatus())
        .isEqualTo(BatchStatus.UNKNOWN);
    assertThat(output.getOut())
        .containsPattern(
            "ERROR .*BatchStartupCleaner - 일일 배치가 완료되지 않았습니다\\. targetDate=2031-03-31, steps=\\[COLLECT_WEATHER\\]");

    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    JobExecution restarted = jobRepository.getJobExecution(item.id());
    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isNotEqualTo(stale.getJobInstance().getId());
    assertThat(restarted.getJobParameters().getLong(DailyBatchLauncher.RERUN)).isEqualTo(1L);
  }

  private JobExecution execution(LocalDate targetDate, BatchStatus status) {
    JobExecution execution =
        jobRepository.createJobExecution(
            DailyBatchLauncher.JOB_NAME, BatchFixture.parameters(targetDate, 0));
    execution.setStatus(status);
    jobRepository.update(execution);
    return execution;
  }

  private StepExecution startedStep(JobExecution execution) {
    return step(execution, "CLOSE_RECRUITING", BatchStatus.STARTED);
  }

  private StepExecution step(JobExecution execution, String name, BatchStatus status) {
    StepExecution step = jobRepository.createStepExecution(name, execution);
    step.setStatus(status);
    jobRepository.update(step);
    return step;
  }
}
