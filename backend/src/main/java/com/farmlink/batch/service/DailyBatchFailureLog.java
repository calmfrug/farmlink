package com.farmlink.batch.service;

import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.step.StepExecution;

public final class DailyBatchFailureLog {

  private DailyBatchFailureLog() {}

  public static void log(Logger log, JobExecution execution) {
    LocalDate targetDate =
        execution.getJobParameters().getLocalDate(DailyBatchLauncher.TARGET_DATE);
    List<String> incompleteSteps =
        execution.getStepExecutions().stream()
            .filter(step -> step.getStatus() != BatchStatus.COMPLETED)
            .map(StepExecution::getStepName)
            .toList();
    log.error("일일 배치가 완료되지 않았습니다. targetDate={}, steps={}", targetDate, incompleteSteps);
  }
}
