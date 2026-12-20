package com.farmlink.batch.config;

import com.farmlink.batch.service.DailyBatchLauncher;
import java.time.LocalDate;
import java.util.function.ToLongFunction;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

class CountingTasklet implements Tasklet {

  private final ToLongFunction<LocalDate> task;

  CountingTasklet(ToLongFunction<LocalDate> task) {
    this.task = task;
  }

  @Override
  public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
    LocalDate targetDate =
        contribution
            .getStepExecution()
            .getJobParameters()
            .getLocalDate(DailyBatchLauncher.TARGET_DATE);
    addCounts(contribution, task.applyAsLong(targetDate));
    return RepeatStatus.FINISHED;
  }

  static void addCounts(StepContribution contribution, long count) {
    for (long i = 0; i < count; i++) {
      contribution.incrementReadCount();
    }
    contribution.incrementWriteCount(count);
  }
}
