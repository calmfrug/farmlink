package com.farmlink.batch.config;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.service.DailyBatchLauncher;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.dao.PessimisticLockingFailureException;

class ExpireRetryListener implements StepExecutionListener {

  private static final Logger log = LoggerFactory.getLogger(ExpireRetryListener.class);

  private final ApplicationService applicationService;

  ExpireRetryListener(ApplicationService applicationService) {
    this.applicationService = applicationService;
  }

  @Override
  public ExitStatus afterStep(StepExecution stepExecution) {
    if (stepExecution.getStatus() != BatchStatus.COMPLETED
        || stepExecution.getWriteCount() == stepExecution.getReadCount()) {
      return stepExecution.getExitStatus();
    }
    // Spring Batch는 afterStep에서 난 예외를 로그로만 남기고 Step을 COMPLETED로 둔다.
    try {
      retry(stepExecution);
      return stepExecution.getExitStatus();
    } catch (RuntimeException e) {
      log.error("응답 기한 만료 재처리에 실패했습니다.", e);
      stepExecution.addFailureException(e);
      stepExecution.setStatus(BatchStatus.FAILED);
      return ExitStatus.FAILED.addExitDescription(e);
    }
  }

  private void retry(StepExecution stepExecution) {
    LocalDate targetDate =
        stepExecution
            .getJobExecution()
            .getJobParameters()
            .getLocalDate(DailyBatchLauncher.TARGET_DATE);
    Map<Long, List<ExpirableApplication>> targetsByJob =
        applicationService.findExpireTargets(targetDate).stream()
            .collect(
                Collectors.groupingBy(
                    ExpirableApplication::jobPostId, TreeMap::new, Collectors.toList()));
    targetsByJob.forEach((jobId, targets) -> {
      try {
        int expired = applicationService.expireUnansweredOfJob(jobId, targets).size();
        stepExecution.setWriteCount(stepExecution.getWriteCount() + expired);
      } catch (PessimisticLockingFailureException e) {
        log.warn(
            "응답 기한 만료 공고를 다시 잠그지 못해 다음 배치로 넘깁니다. jobPostId={}, code={}",
            jobId,
            e.getClass().getSimpleName());
      }
    });
  }
}
