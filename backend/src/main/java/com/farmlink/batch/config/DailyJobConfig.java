package com.farmlink.batch.config;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.domain.DailyStep;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchSuccessSignal;
import com.farmlink.batch.service.DailyBatchTasks;
import com.farmlink.batch.service.GradeTargetPlanner;
import com.farmlink.batch.service.PurgeWithdrawnService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.grade.domain.GradePolicy;
import com.farmlink.grade.dto.GradeChangeResult;
import com.farmlink.grade.service.GradeService;
import com.farmlink.member.domain.StoredHistoryChanges;
import com.farmlink.member.domain.StoredPhone;
import com.farmlink.member.service.HistoryPhoneReencryptService;
import com.farmlink.member.service.MemberService;
import com.farmlink.member.service.PhoneReencryptService;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToLongBiFunction;
import java.util.function.ToLongFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.batch.autoconfigure.BatchTaskExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.interceptor.DefaultTransactionAttribute;

@Configuration
@EnableScheduling
public class DailyJobConfig {

  private static final Logger log = LoggerFactory.getLogger(DailyJobConfig.class);

  public static final int CLOSE_RECRUITING_CHUNK_ROWS = 200;
  public static final int COMPLETE_POSTS_CHUNK_SIZE = 50;
  static final int EXPIRE_APPLICATIONS_CHUNK_SIZE = 50;
  public static final int AUTO_ATTENDANCE_CHUNK_SIZE = 50;
  static final int GRADE_CHUNK_SIZE = 500;
  static final int REENCRYPT_PHONE_CHUNK_SIZE = 1_000;
  static final int REENCRYPT_HISTORY_PHONE_CHUNK_SIZE = 1_000;
  static final int PURGE_WITHDRAWN_CHUNK_SIZE = 1;
  public static final int PURGE_NOTIFICATIONS_CHUNK_ROWS = 1_000;
  static final int SKIP_LIMIT = 100;
  static final int GRADE_SKIP_LIMIT = 10;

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
  ExpireTargetReader expireTargetReader(
      ApplicationService applicationService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate) {
    return new ExpireTargetReader(applicationService, targetDate);
  }

  @Bean
  @StepScope
  ItemWriter<ExpirableApplication> expireApplicationsWriter(ApplicationService applicationService) {
    return chunk -> {
      Set<Long> expired =
          Set.copyOf(applicationService.expireUnanswered(List.copyOf(chunk.getItems())));
      var iterator = chunk.iterator();
      while (iterator.hasNext()) {
        if (!expired.contains(iterator.next().id())) {
          iterator.remove();
        }
      }
    };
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
    return chunk -> applicationService.autoAttend(List.copyOf(chunk.getItems()), targetDate);
  }

  @Bean
  @StepScope
  GradeTargets gradeTargets(
      GradeTargetPlanner planner,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate,
      @Value("#{stepExecution.id}") long stepExecutionId) {
    return new GradeTargets(planner, targetDate, stepExecutionId);
  }

  @Bean
  @StepScope
  GradeTargetReader gradeTargetReader(
      GradeService gradeService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate,
      GradeTargets gradeTargets) {
    return new GradeTargetReader(gradeService, targetDate, gradeTargets);
  }

  @Bean
  @StepScope
  ItemWriter<Long> gradeWriter(
      GradeService gradeService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate,
      GradeTargets gradeTargets) {
    List<GradePolicy> policies = gradeService.findPoliciesHighestFirst();
    return chunk -> {
      List<Long> changed =
          gradeService.recalculateAll(List.copyOf(chunk.getItems()), targetDate, policies).stream()
              .filter(result -> result.outcome() == GradeChangeResult.Outcome.CHANGED)
              .map(GradeChangeResult::memberId)
              .toList();
      List<Long> missed = gradeTargets.plan().missedAmong(changed);
      if (!missed.isEmpty()) {
        log.warn("등급 증분 대상에서 빠졌던 회원이 있습니다. memberIds={}", missed);
      }
    };
  }

  @Bean
  @StepScope
  ReencryptPhoneTargetReader reencryptPhoneTargetReader(
      PhoneReencryptService phoneReencryptService) {
    return new ReencryptPhoneTargetReader(phoneReencryptService);
  }

  @Bean
  @StepScope
  ItemWriter<StoredPhone> reencryptPhoneWriter(PhoneReencryptService phoneReencryptService) {
    return chunk -> {
      var iterator = chunk.iterator();
      while (iterator.hasNext()) {
        StoredPhone target = iterator.next();
        if (!phoneReencryptService.reencrypt(target)) {
          iterator.remove();
        }
      }
    };
  }

  @Bean
  @StepScope
  ReencryptHistoryPhoneTargetReader reencryptHistoryPhoneTargetReader(
      HistoryPhoneReencryptService historyPhoneReencryptService) {
    return new ReencryptHistoryPhoneTargetReader(historyPhoneReencryptService);
  }

  @Bean
  @StepScope
  ItemWriter<StoredHistoryChanges> reencryptHistoryPhoneWriter(
      HistoryPhoneReencryptService historyPhoneReencryptService) {
    return chunk -> {
      var iterator = chunk.iterator();
      while (iterator.hasNext()) {
        StoredHistoryChanges target = iterator.next();
        if (!historyPhoneReencryptService.reencrypt(target)) {
          iterator.remove();
        }
      }
    };
  }

  @Bean
  @StepScope
  PurgeTargetReader purgeTargetReader(
      MemberService memberService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate) {
    return new PurgeTargetReader(memberService, targetDate);
  }

  @Bean
  @StepScope
  ItemWriter<Long> purgeWithdrawnWriter(
      PurgeWithdrawnService purgeWithdrawnService,
      @Value("#{jobParameters['" + DailyBatchLauncher.TARGET_DATE + "']}") LocalDate targetDate) {
    return chunk -> {
      var iterator = chunk.iterator();
      while (iterator.hasNext()) {
        Long memberId = iterator.next();
        if (!purgeWithdrawnService.purge(memberId, targetDate)) {
          iterator.remove();
        }
      }
    };
  }

  @Bean
  Job dailyJob(
      JobRepository jobRepository,
      PlatformTransactionManager transactionManager,
      DailyBatchTasks tasks,
      DailyBatchSuccessSignal successSignal,
      ApplicationService applicationService,
      ExpireTargetReader expireTargetReader,
      ItemWriter<ExpirableApplication> expireApplicationsWriter,
      AutoAttendTargetReader autoAttendTargetReader,
      ItemWriter<Long> autoAttendWriter,
      GradeTargetReader gradeTargetReader,
      ItemWriter<Long> gradeWriter,
      ReencryptPhoneTargetReader reencryptPhoneTargetReader,
      ItemWriter<StoredPhone> reencryptPhoneWriter,
      ReencryptHistoryPhoneTargetReader reencryptHistoryPhoneTargetReader,
      ItemWriter<StoredHistoryChanges> reencryptHistoryPhoneWriter,
      PurgeTargetReader purgeTargetReader,
      ItemWriter<Long> purgeWithdrawnWriter)
      throws Exception {
    StepFactory steps = new StepFactory(jobRepository, transactionManager);
    Step expireApplications =
        new StepBuilder(DailyStep.EXPIRE_APPLICATIONS.name(), jobRepository)
            .<ExpirableApplication, ExpirableApplication>chunk(EXPIRE_APPLICATIONS_CHUNK_SIZE)
            .transactionManager(transactionManager)
            .reader(expireTargetReader)
            .writer(expireApplicationsWriter)
            .build();
    Step retryExpireApplications =
        new StepBuilder(DailyStep.RETRY_EXPIRE_APPLICATIONS.name(), jobRepository)
            .tasklet(
                new RetryExpireTasklet(applicationService, transactionManager), transactionManager)
            .transactionAttribute(
                new DefaultTransactionAttribute(TransactionDefinition.PROPAGATION_NOT_SUPPORTED))
            .build();
    Step autoAttendance =
        new StepBuilder(DailyStep.AUTO_ATTENDANCE.name(), jobRepository)
            .<Long, Long>chunk(AUTO_ATTENDANCE_CHUNK_SIZE)
            .transactionManager(transactionManager)
            .reader(autoAttendTargetReader)
            .writer(autoAttendWriter)
            .faultTolerant()
            .skip(BusinessException.class)
            .skip(PessimisticLockingFailureException.class)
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
            .skip(PessimisticLockingFailureException.class)
            .skipLimit(GRADE_SKIP_LIMIT)
            .skipListener(new GradeSkipListener())
            .build();
    Step reencryptPhone =
        new StepBuilder(DailyStep.REENCRYPT_PHONE.name(), jobRepository)
            .<StoredPhone, StoredPhone>chunk(REENCRYPT_PHONE_CHUNK_SIZE)
            .transactionManager(transactionManager)
            .reader(reencryptPhoneTargetReader)
            .writer(reencryptPhoneWriter)
            .build();
    Step reencryptHistoryPhone =
        new StepBuilder(DailyStep.REENCRYPT_HISTORY_PHONE.name(), jobRepository)
            .<StoredHistoryChanges, StoredHistoryChanges>chunk(REENCRYPT_HISTORY_PHONE_CHUNK_SIZE)
            .transactionManager(transactionManager)
            .reader(reencryptHistoryPhoneTargetReader)
            .writer(reencryptHistoryPhoneWriter)
            .build();
    Step purgeWithdrawn =
        new StepBuilder(DailyStep.PURGE_WITHDRAWN.name(), jobRepository)
            .<Long, Long>chunk(PURGE_WITHDRAWN_CHUNK_SIZE)
            .transactionManager(transactionManager)
            .reader(purgeTargetReader)
            .writer(purgeWithdrawnWriter)
            .faultTolerant()
            .skip(BusinessException.class)
            .skipLimit(SKIP_LIMIT)
            .skipListener(new PurgeWithdrawnSkipListener())
            .build();
    Step collectWeather =
        new StepBuilder(DailyStep.COLLECT_WEATHER.name(), jobRepository)
            .tasklet(new WeatherCollectTasklet(tasks), transactionManager)
            .transactionAttribute(
                new DefaultTransactionAttribute(TransactionDefinition.PROPAGATION_NOT_SUPPORTED))
            .build();
    List<List<Step>> chains =
        List.of(
            List.of(
                steps.chunked(
                    DailyStep.CLOSE_RECRUITING,
                    targetDate ->
                        tasks.closeRecruitingChunks(targetDate, CLOSE_RECRUITING_CHUNK_ROWS),
                    tasks::closeRecruiting),
                expireApplications,
                autoAttendance,
                steps.tasklet(DailyStep.ATTENDANCE_NOTICE, tasks::noticeAttendance),
                steps.chunked(
                    DailyStep.COMPLETE_POSTS,
                    targetDate -> tasks.completePostsChunks(targetDate, COMPLETE_POSTS_CHUNK_SIZE),
                    tasks::completePosts),
                retryExpireApplications),
            List.of(grade),
            List.of(steps.tasklet(DailyStep.STATS, tasks::stats)),
            List.of(steps.tasklet(DailyStep.RESTORE_BLINDED, tasks::restoreBlinds)),
            List.of(steps.tasklet(DailyStep.REMIND_WORK, tasks::remindWork)),
            List.of(collectWeather, steps.tasklet(DailyStep.ALERT_WEATHER, tasks::alertWeather)),
            List.of(reencryptPhone),
            List.of(reencryptHistoryPhone),
            List.of(purgeWithdrawn),
            List.of(
                steps.repeating(
                    DailyStep.PURGE_NOTIFICATIONS,
                    targetDate ->
                        tasks.purgeNotifications(targetDate, PURGE_NOTIFICATIONS_CHUNK_ROWS),
                    PURGE_NOTIFICATIONS_CHUNK_ROWS)));
    DailyJob job = new DailyJob(DailyBatchLauncher.JOB_NAME, chains);
    job.setJobRepository(jobRepository);
    job.registerJobExecutionListener(new DailyJobExecutionListener(successSignal));
    return job;
  }

  private record StepFactory(
      JobRepository jobRepository, PlatformTransactionManager transactionManager) {

    Step tasklet(DailyStep step, ToLongFunction<LocalDate> task) {
      return new StepBuilder(step.name(), jobRepository)
          .tasklet(new CountingTasklet(task), transactionManager)
          .build();
    }

    Step repeating(DailyStep step, ToLongFunction<LocalDate> chunkTask, long chunkRows) {
      return new StepBuilder(step.name(), jobRepository)
          .tasklet(new RepeatingCountingTasklet(chunkTask, chunkRows), transactionManager)
          .build();
    }

    Step chunked(
        DailyStep step,
        Function<LocalDate, List<List<Long>>> chunkLoader,
        ToLongBiFunction<LocalDate, List<Long>> chunkTask) {
      return new StepBuilder(step.name(), jobRepository)
          .tasklet(new ChunkedCountingTasklet(chunkLoader, chunkTask), transactionManager)
          .build();
    }
  }
}
