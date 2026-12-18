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

  private final List<List<Step>> chains;

  public DailyJob(String name, List<List<Step>> chains) {
    super(name);
    setSteps(chains.stream().flatMap(List::stream).toList());
    this.chains = chains.stream().map(List::copyOf).toList();
  }

  @Override
  protected void doExecute(JobExecution execution)
      throws JobInterruptedException, JobRestartException, StartLimitExceededException {
    boolean failed = false;
    for (List<Step> chain : chains) {
      for (Step step : chain) {
        StepExecution stepExecution = handleStep(step, execution);
        BatchStatus status = stepExecution.getStatus();
        if (status == BatchStatus.UNKNOWN) {
          execution.setStatus(BatchStatus.UNKNOWN);
          execution.setExitStatus(ExitStatus.UNKNOWN);
          return;
        }
        if (status != BatchStatus.COMPLETED) {
          failed = true;
          break;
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
