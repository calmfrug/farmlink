package com.farmlink.batch.config;

import java.util.List;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInterruptedException;
import org.springframework.batch.core.job.SimpleJob;
import org.springframework.batch.core.job.StartLimitExceededException;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepExecution;

public class DailyJob extends SimpleJob {

  private static final int ORDERED_STEP_COUNT = 5;

  private final List<Step> orderedSteps;

  public DailyJob(String name, List<Step> steps) {
    super(name);
    setSteps(steps);
    this.orderedSteps = List.copyOf(steps);
  }

  @Override
  protected void doExecute(JobExecution execution)
      throws JobInterruptedException, JobRestartException, StartLimitExceededException {
    boolean failed = false;
    boolean orderedGroupStopped = false;
    for (int index = 0; index < orderedSteps.size(); index++) {
      if (index < ORDERED_STEP_COUNT && orderedGroupStopped) {
        continue;
      }
      StepExecution stepExecution = handleStep(orderedSteps.get(index), execution);
      BatchStatus status = stepExecution.getStatus();
      if (status == BatchStatus.UNKNOWN) {
        execution.setStatus(BatchStatus.UNKNOWN);
        execution.setExitStatus(ExitStatus.UNKNOWN);
        return;
      }
      if (status != BatchStatus.COMPLETED) {
        failed = true;
        if (index < ORDERED_STEP_COUNT) {
          orderedGroupStopped = true;
        }
      }
    }
    if (failed) {
      execution.setStatus(BatchStatus.FAILED);
      execution.setExitStatus(ExitStatus.FAILED);
    } else {
      execution.setStatus(BatchStatus.COMPLETED);
      execution.setExitStatus(ExitStatus.COMPLETED);
    }
  }
}
