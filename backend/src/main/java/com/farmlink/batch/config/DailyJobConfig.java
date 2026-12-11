package com.farmlink.batch.config;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.domain.DailyStep;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchTasks;
import com.farmlink.common.exception.BusinessException;
import java.time.LocalDate;
import java.util.function.ToLongFunction;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.batch.autoconfigure.BatchTaskExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@EnableScheduling
public class DailyJobConfig {

  static final int AUTO_ATTENDANCE_CHUNK_SIZE = 1;
  static final int SKIP_LIMIT = 100;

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
  @StepScope
  AutoAttendTargetReader autoAttendTargetReader(
      ApplicationService applicationService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate) {
    return new AutoAttendTargetReader(applicationService, targetDate);
  }

  @Bean
  @StepScope
  ItemWriter<Long> autoAttendWriter(
      ApplicationService applicationService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate) {
    return chunk -> chunk.forEach(id -> applicationService.autoAttend(id, targetDate));
  }

  @Bean
  Job dailyJob(
      JobRepository jobRepository,
      PlatformTransactionManager transactionManager,
      DailyBatchTasks tasks,
      AutoAttendTargetReader autoAttendTargetReader,
      ItemWriter<Long> autoAttendWriter) {
    StepFactory steps = new StepFactory(jobRepository, transactionManager);
    Step autoAttendance =
        new StepBuilder(DailyStep.AUTO_ATTENDANCE.name(), jobRepository)
            .<Long, Long>chunk(AUTO_ATTENDANCE_CHUNK_SIZE)
            .transactionManager(transactionManager)
            .reader(autoAttendTargetReader)
            .writer(autoAttendWriter)
            .faultTolerant()
            .skip(BusinessException.class)
            .skipLimit(SKIP_LIMIT)
            .skipListener(new AutoAttendanceSkipListener())
            .build();
    return new JobBuilder(DailyBatchLauncher.JOB_NAME, jobRepository)
        .start(steps.tasklet(DailyStep.CLOSE_RECRUITING, tasks::closeRecruiting))
        .next(autoAttendance)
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
