package com.farmlink.batch.service;

import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Service;

@Service
public class BatchStartupCleaner implements SmartInitializingSingleton {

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
      execution.setStatus(BatchStatus.FAILED);
      execution.setEndTime(now);
      for (StepExecution step : execution.getStepExecutions()) {
        if (step.getStatus().isRunning()) {
          step.setStatus(BatchStatus.FAILED);
          step.setEndTime(now);
          jobRepository.update(step);
        }
      }
      jobRepository.update(execution);
    }
  }
}
