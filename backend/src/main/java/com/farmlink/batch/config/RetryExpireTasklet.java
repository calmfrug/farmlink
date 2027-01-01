package com.farmlink.batch.config;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.service.DailyBatchLauncher;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class RetryExpireTasklet implements Tasklet {

  private static final Logger log = LoggerFactory.getLogger(RetryExpireTasklet.class);
  private static final String PROGRESS_KEY = RetryExpireTasklet.class.getName() + ".progress";

  private final ApplicationService applicationService;
  private final TransactionTemplate transaction;

  RetryExpireTasklet(
      ApplicationService applicationService, PlatformTransactionManager transactionManager) {
    this.applicationService = applicationService;
    this.transaction = new TransactionTemplate(transactionManager);
  }

  @Override
  public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
    LocalDate targetDate =
        contribution
            .getStepExecution()
            .getJobParameters()
            .getLocalDate(DailyBatchLauncher.TARGET_DATE);
    Progress progress = progress(chunkContext, targetDate);
    Map.Entry<Long, List<ExpirableApplication>> next = progress.remaining().pollFirstEntry();
    if (next != null) {
      int expired = expireOfJob(next.getKey(), next.getValue(), progress.lockedJobIds());
      CountingTasklet.addCounts(contribution, expired);
      return RepeatStatus.CONTINUABLE;
    }
    requireNothingLeft(progress.lockedJobIds(), targetDate);
    return RepeatStatus.FINISHED;
  }

  private Progress progress(ChunkContext chunkContext, LocalDate targetDate) {
    Progress progress = (Progress) chunkContext.getAttribute(PROGRESS_KEY);
    if (progress == null) {
      progress = new Progress(targetsByJob(targetDate), new TreeSet<>());
      chunkContext.setAttribute(PROGRESS_KEY, progress);
    }
    return progress;
  }

  private int expireOfJob(
      Long jobId, List<ExpirableApplication> targets, TreeSet<Long> lockedJobIds) {
    try {
      return applicationService.expireUnansweredOfJob(jobId, targets).size();
    } catch (PessimisticLockingFailureException e) {
      lockedJobIds.add(jobId);
      return expireAvailable(jobId, targets);
    }
  }

  private void requireNothingLeft(TreeSet<Long> lockedJobIds, LocalDate targetDate) {
    if (lockedJobIds.isEmpty()) {
      return;
    }
    lockedJobIds.retainAll(targetsByJob(targetDate).keySet());
    if (!lockedJobIds.isEmpty()) {
      throw new IllegalStateException(
          "응답 기한이 지난 지원이 잠겨 있어 취소하지 못했습니다. 다음 재실행에서 다시 처리합니다. jobPostIds=" + lockedJobIds);
    }
  }

  private TreeMap<Long, List<ExpirableApplication>> targetsByJob(LocalDate targetDate) {
    return applicationService.findExpireTargets(targetDate).stream()
        .collect(
            Collectors.groupingBy(
                ExpirableApplication::jobPostId, TreeMap::new, Collectors.toList()));
  }

  private int expireAvailable(Long jobId, List<ExpirableApplication> targets) {
    try {
      return transaction.execute(status -> applicationService.expireUnanswered(targets)).size();
    } catch (PessimisticLockingFailureException e) {
      log.warn(
          "응답 기한 만료 재처리에서 잠기지 않은 지원도 취소하지 못했습니다. jobPostId={}, code={}",
          jobId,
          e.getClass().getSimpleName());
      return 0;
    }
  }

  private record Progress(
      TreeMap<Long, List<ExpirableApplication>> remaining, TreeSet<Long> lockedJobIds) {}
}
