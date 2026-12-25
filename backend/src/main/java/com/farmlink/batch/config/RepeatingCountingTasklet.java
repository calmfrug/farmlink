package com.farmlink.batch.config;

import com.farmlink.batch.service.DailyBatchLauncher;
import java.time.LocalDate;
import java.util.function.ToLongFunction;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

class RepeatingCountingTasklet implements Tasklet {

  private final ToLongFunction<LocalDate> chunkTask;
  private final long chunkRows;

  RepeatingCountingTasklet(ToLongFunction<LocalDate> chunkTask, long chunkRows) {
    this.chunkTask = chunkTask;
    this.chunkRows = chunkRows;
  }

  @Override
  public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
    LocalDate targetDate =
        contribution
            .getStepExecution()
            .getJobParameters()
            .getLocalDate(DailyBatchLauncher.TARGET_DATE);
    long count = chunkTask.applyAsLong(targetDate);
    CountingTasklet.addCounts(contribution, count);
    return count < chunkRows ? RepeatStatus.FINISHED : RepeatStatus.CONTINUABLE;
  }
}
