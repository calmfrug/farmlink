package com.farmlink.batch.config;

import com.farmlink.batch.service.DailyBatchLauncher;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToLongBiFunction;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

class ChunkedCountingTasklet implements Tasklet {

  private static final String TARGETS_KEY = ChunkedCountingTasklet.class.getName() + ".targets";
  private static final String NEXT_KEY = ChunkedCountingTasklet.class.getName() + ".next";

  private final int chunkSize;
  private final Function<LocalDate, List<Long>> targetLoader;
  private final ToLongBiFunction<LocalDate, List<Long>> chunkTask;

  ChunkedCountingTasklet(
      int chunkSize,
      Function<LocalDate, List<Long>> targetLoader,
      ToLongBiFunction<LocalDate, List<Long>> chunkTask) {
    this.chunkSize = chunkSize;
    this.targetLoader = targetLoader;
    this.chunkTask = chunkTask;
  }

  @Override
  public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
    LocalDate targetDate =
        contribution
            .getStepExecution()
            .getJobParameters()
            .getLocalDate(DailyBatchLauncher.TARGET_DATE);
    List<Long> targets = targets(chunkContext, targetDate);
    Integer next = (Integer) chunkContext.getAttribute(NEXT_KEY);
    int from = next == null ? 0 : next;
    int to = Math.min(from + chunkSize, targets.size());
    long count = chunkTask.applyAsLong(targetDate, List.copyOf(targets.subList(from, to)));
    CountingTasklet.addCounts(contribution, count);
    if (to >= targets.size()) {
      return RepeatStatus.FINISHED;
    }
    chunkContext.setAttribute(NEXT_KEY, to);
    return RepeatStatus.CONTINUABLE;
  }

  @SuppressWarnings("unchecked")
  private List<Long> targets(ChunkContext chunkContext, LocalDate targetDate) {
    List<Long> targets = (List<Long>) chunkContext.getAttribute(TARGETS_KEY);
    if (targets == null) {
      targets = targetLoader.apply(targetDate);
      chunkContext.setAttribute(TARGETS_KEY, targets);
    }
    return targets;
  }
}
