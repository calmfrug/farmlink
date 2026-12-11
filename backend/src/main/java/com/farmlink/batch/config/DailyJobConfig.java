package com.farmlink.batch.config;

import com.farmlink.batch.domain.DailyStep;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchTasks;
import java.time.LocalDate;
import java.util.function.ToLongFunction;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.boot.batch.autoconfigure.BatchTaskExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@EnableScheduling
public class DailyJobConfig {

  @Bean
  @BatchTaskExecutor
  static ThreadPoolTaskExecutor batchTaskExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setThreadNamePrefix("daily-batch-");
    return executor;
  }

  @Bean
  Job dailyJob(
      JobRepository jobRepository,
      PlatformTransactionManager transactionManager,
      DailyBatchTasks tasks) {
    StepFactory steps = new StepFactory(jobRepository, transactionManager);
    return new JobBuilder(DailyBatchLauncher.JOB_NAME, jobRepository)
        .start(steps.tasklet(DailyStep.CLOSE_RECRUITING, tasks::closeRecruiting))
        .next(steps.tasklet(DailyStep.AUTO_ATTENDANCE, tasks::autoAttendance))
        .next(steps.tasklet(DailyStep.COMPLETE_POSTS, tasks::completePosts))
        .next(steps.tasklet(DailyStep.GRADE, tasks::grade))
        .next(steps.tasklet(DailyStep.STATS, tasks::stats))
        .build();
  }

  private record StepFactory(
      JobRepository jobRepository, PlatformTransactionManager transactionManager) {

    Step tasklet(DailyStep step, ToLongFunction<LocalDate> task) {
      return new StepBuilder(step.name(), jobRepository)
          .tasklet(new CountingTasklet(task), transactionManager)
          .build();
    }
  }
}
