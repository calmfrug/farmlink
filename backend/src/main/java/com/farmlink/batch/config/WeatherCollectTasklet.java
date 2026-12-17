package com.farmlink.batch.config;

import com.farmlink.batch.service.DailyBatchTasks;
import com.farmlink.weather.domain.ForecastCollection;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

class WeatherCollectTasklet implements Tasklet {

  private final DailyBatchTasks tasks;

  WeatherCollectTasklet(DailyBatchTasks tasks) {
    this.tasks = tasks;
  }

  @Override
  public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
    ForecastCollection result = tasks.collectWeather();
    for (long i = 0; i < result.targetCount(); i++) {
      contribution.incrementReadCount();
    }
    contribution.incrementWriteCount(result.collectedCount());
    return RepeatStatus.FINISHED;
  }
}
