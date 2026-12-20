package com.farmlink.support;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;

import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchTasks;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

public final class BatchFixture {

  public static final Duration WAIT = Duration.ofSeconds(30);

  public record Hold(CountDownLatch entered, CountDownLatch release) {

    public boolean awaitEntered() throws InterruptedException {
      return entered.await(WAIT.toSeconds(), TimeUnit.SECONDS);
    }
  }

  private BatchFixture() {}

  public static void deleteExecutionsAndStats(JdbcTemplate jdbc) {
    jdbc.update("DELETE FROM daily_stat");
    jdbc.update("DELETE FROM BATCH_STEP_EXECUTION_CONTEXT");
    jdbc.update("DELETE FROM BATCH_STEP_EXECUTION");
    jdbc.update("DELETE FROM BATCH_JOB_EXECUTION_CONTEXT");
    jdbc.update("DELETE FROM BATCH_JOB_EXECUTION_PARAMS");
    jdbc.update("DELETE FROM BATCH_JOB_EXECUTION");
    jdbc.update("DELETE FROM BATCH_JOB_INSTANCE");
  }

  public static Hold holdCloseRecruiting(DailyBatchTasks tasks) {
    Hold hold = new Hold(new CountDownLatch(1), new CountDownLatch(1));
    doAnswer(
            invocation -> {
              hold.entered().countDown();
              hold.release().await(WAIT.toSeconds(), TimeUnit.SECONDS);
              return List.of();
            })
        .when(tasks)
        .closeRecruitingChunks(any(), anyInt());
    return hold;
  }

  public static void awaitIdle(JobRepository jobRepository, ThreadPoolTaskExecutor executor) {
    await()
        .atMost(WAIT)
        .until(() ->
            jobRepository.findRunningJobExecutions(DailyBatchLauncher.JOB_NAME).isEmpty()
                && executor.getActiveCount() == 0);
  }

  public static JobParameters parameters(LocalDate targetDate, long rerun) {
    return new JobParametersBuilder()
        .addLocalDate(DailyBatchLauncher.TARGET_DATE, targetDate)
        .addLong(DailyBatchLauncher.RERUN, rerun)
        .toJobParameters();
  }

  public static List<Long> executionIds(JdbcTemplate jdbc) {
    return jdbc.queryForList(
        "SELECT JOB_EXECUTION_ID FROM BATCH_JOB_EXECUTION ORDER BY JOB_EXECUTION_ID", Long.class);
  }

  public static List<String> stepNames(JdbcTemplate jdbc, long executionId) {
    return jdbc.queryForList(
        "SELECT STEP_NAME FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID = ?"
            + " ORDER BY STEP_EXECUTION_ID",
        String.class,
        executionId);
  }
}
