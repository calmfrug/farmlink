package com.farmlink.batch.config;

import com.farmlink.batch.service.DailyBatchFailureLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.step.StepExecution;

class DailyJobExecutionListener implements JobExecutionListener {

  private static final Logger log = LoggerFactory.getLogger(DailyJobExecutionListener.class);

  @Override
  public void afterJob(JobExecution execution) {
    if (execution.getStatus() != BatchStatus.COMPLETED) {
      DailyBatchFailureLog.log(log, execution);
    }
    for (StepExecution step : execution.getStepExecutions()) {
      long skipCount = step.getSkipCount();
      if (skipCount > 0) {
        log.warn("일 배치 Step에서 건너뛴 항목이 있습니다. step={}, skipCount={}", step.getStepName(), skipCount);
      }
    }
  }
}
