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

  private static final String CHUNKS_KEY = ChunkedCountingTasklet.class.getName() + ".chunks";
  private static final String NEXT_KEY = ChunkedCountingTasklet.class.getName() + ".next";

  private final Function<LocalDate, List<List<Long>>> chunkLoader;
  private final ToLongBiFunction<LocalDate, List<Long>> chunkTask;

  ChunkedCountingTasklet(
      Function<LocalDate, List<List<Long>>> chunkLoader,
      ToLongBiFunction<LocalDate, List<Long>> chunkTask) {
    this.chunkLoader = chunkLoader;
    this.chunkTask = chunkTask;
  }

  @Override
  public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
    LocalDate targetDate =
        contribution
            .getStepExecution()
            .getJobParameters()
            .getLocalDate(DailyBatchLauncher.TARGET_DATE);
    List<List<Long>> chunks = chunks(chunkContext, targetDate);
    Integer next = (Integer) chunkContext.getAttribute(NEXT_KEY);
    int index = next == null ? 0 : next;
    if (index >= chunks.size()) {
      return RepeatStatus.FINISHED;
    }
    long count = chunkTask.applyAsLong(targetDate, chunks.get(index));
    CountingTasklet.addCounts(contribution, count);
    if (index + 1 >= chunks.size()) {
      return RepeatStatus.FINISHED;
    }
    chunkContext.setAttribute(NEXT_KEY, index + 1);
    return RepeatStatus.CONTINUABLE;
  }

  @SuppressWarnings("unchecked")
  private List<List<Long>> chunks(ChunkContext chunkContext, LocalDate targetDate) {
    List<List<Long>> chunks = (List<List<Long>>) chunkContext.getAttribute(CHUNKS_KEY);
    if (chunks == null) {
      chunks = chunkLoader.apply(targetDate);
      chunkContext.setAttribute(CHUNKS_KEY, chunks);
    }
    return chunks;
  }
}
