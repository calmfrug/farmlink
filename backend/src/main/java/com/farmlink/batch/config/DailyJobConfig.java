package com.farmlink.batch.config;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.domain.DailyStep;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchTasks;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.grade.domain.GradePolicy;
import com.farmlink.grade.service.GradeService;
import java.time.LocalDate;
import java.util.List;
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
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.interceptor.DefaultTransactionAttribute;

@Configuration
@EnableScheduling
public class DailyJobConfig {

  static final int AUTO_ATTENDANCE_CHUNK_SIZE = 1;
  static final int GRADE_CHUNK_SIZE = 100;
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
  @StepScope
  GradeTargetReader gradeTargetReader(
      GradeService gradeService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate) {
    return new GradeTargetReader(gradeService, targetDate);
  }

  @Bean
  @StepScope
  ItemWriter<Long> gradeWriter(
      GradeService gradeService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate) {
    List<GradePolicy> policies = gradeService.findPoliciesHighestFirst();
    return chunk ->
        gradeService.recalculateAll(List.copyOf(chunk.getItems()), targetDate, policies);
  }

  @Bean
  Job dailyJob(
      JobRepository jobRepository,
      PlatformTransactionManager transactionManager,
      DailyBatchTasks tasks,
      AutoAttendTargetReader autoAttendTargetReader,
      ItemWriter<Long> autoAttendWriter,
      GradeTargetReader gradeTargetReader,
      ItemWriter<Long> gradeWriter) {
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
    Step grade =
        new StepBuilder(DailyStep.GRADE.name(), jobRepository)
            .<Long, Long>chunk(GRADE_CHUNK_SIZE)
            .transactionManager(transactionManager)
            .reader(gradeTargetReader)
            .writer(gradeWriter)
            .faultTolerant()
            .skip(BusinessException.class)
            .skipLimit(SKIP_LIMIT)
            .skipListener(new GradeSkipListener())
            .build();
    Step collectWeather =
        new StepBuilder(DailyStep.COLLECT_WEATHER.name(), jobRepository)
            .tasklet(new WeatherCollectTasklet(tasks), transactionManager)
            .transactionAttribute(
                new DefaultTransactionAttribute(TransactionDefinition.PROPAGATION_NOT_SUPPORTED))
            .build();
    return new JobBuilder(DailyBatchLauncher.JOB_NAME, jobRepository)
        .start(steps.tasklet(DailyStep.CLOSE_RECRUITING, tasks::closeRecruiting))
        .next(steps.tasklet(DailyStep.EXPIRE_APPLICATIONS, tasks::expireApplications))
        .next(autoAttendance)
        .next(steps.tasklet(DailyStep.ATTENDANCE_NOTICE, tasks::noticeAttendance))
        .next(steps.tasklet(DailyStep.COMPLETE_POSTS, tasks::completePosts))
        .next(grade)
        .next(steps.tasklet(DailyStep.STATS, tasks::stats))
        .next(steps.tasklet(DailyStep.RESTORE_BLINDED, tasks::restoreBlinds))
        .next(steps.tasklet(DailyStep.REMIND_WORK, tasks::remindWork))
        .next(collectWeather)
        .next(steps.tasklet(DailyStep.ALERT_WEATHER, tasks::alertWeather))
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
