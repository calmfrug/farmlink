package com.farmlink.batch.config;

import com.farmlink.application.domain.ExpirableApplication;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.domain.DailyStep;
import com.farmlink.batch.service.DailyBatchLauncher;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.step.item.ChunkOrientedStep;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;

class ExpireApplicationsStep extends ChunkOrientedStep<ExpirableApplication, ExpirableApplication> {

  private static final Logger log = LoggerFactory.getLogger(ExpireApplicationsStep.class);

  private final ApplicationService applicationService;

  ExpireApplicationsStep(
      JobRepository jobRepository,
      PlatformTransactionManager transactionManager,
      ExpireTargetReader reader,
      ItemWriter<ExpirableApplication> writer,
      ApplicationService applicationService) {
    super(
        DailyStep.EXPIRE_APPLICATIONS.name(),
        DailyJobConfig.EXPIRE_APPLICATIONS_CHUNK_SIZE,
        reader,
        writer,
        jobRepository);
    setTransactionManager(transactionManager);
    this.applicationService = applicationService;
  }

  @Override
  protected void doExecute(StepExecution stepExecution) throws Exception {
    super.doExecute(stepExecution);
    if (!stepExecution.isTerminateOnly()
        && stepExecution.getWriteCount() < stepExecution.getReadCount()) {
      retrySkippedJobs(stepExecution);
    }
  }

  private void retrySkippedJobs(StepExecution stepExecution) {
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
            "응답 기한 만료 재처리에서 공고나 지원을 잠그지 못해 다음 배치로 넘깁니다. jobPostId={}, code={}",
            jobId,
            e.getClass().getSimpleName());
      }
    });
  }
}
