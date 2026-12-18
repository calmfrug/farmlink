package com.farmlink.batch.service;

import java.time.Clock;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Service;

@Service
public class BatchStartupCleaner implements SmartInitializingSingleton {

  private static final Logger log = LoggerFactory.getLogger(BatchStartupCleaner.class);

  private final JobRepository jobRepository;
  private final Clock clock;

  public BatchStartupCleaner(JobRepository jobRepository, Clock clock) {
    this.jobRepository = jobRepository;
    this.clock = clock;
  }

  @Override
  public void afterSingletonsInstantiated() {
    LocalDateTime now = LocalDateTime.now(clock);
    for (JobExecution execution :
        jobRepository.findRunningJobExecutions(DailyBatchLauncher.JOB_NAME)) {
      boolean hasUnknownStep =
          execution.getStepExecutions().stream()
              .anyMatch(step -> step.getStatus() == BatchStatus.UNKNOWN);
      execution.setStatus(hasUnknownStep ? BatchStatus.UNKNOWN : BatchStatus.FAILED);
      execution.setEndTime(now);
      for (StepExecution step : execution.getStepExecutions()) {
        if (step.getStatus().isRunning()) {
          step.setStatus(BatchStatus.FAILED);
          step.setEndTime(now);
          jobRepository.update(step);
        }
      }
      jobRepository.update(execution);
      DailyBatchFailureLog.log(log, execution);
    }
  }
}
