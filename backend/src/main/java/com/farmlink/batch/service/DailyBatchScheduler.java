package com.farmlink.batch.service;

import com.farmlink.batch.domain.LastDailyExecution;
import com.farmlink.batch.mapper.BatchExecutionMapper;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchScheduler {

  private static final Logger log = LoggerFactory.getLogger(DailyBatchScheduler.class);

  private final DailyBatchLauncher launcher;
  private final BatchExecutionMapper mapper;
  private final Clock clock;

  public DailyBatchScheduler(
      DailyBatchLauncher launcher, BatchExecutionMapper mapper, Clock clock) {
    this.launcher = launcher;
    this.mapper = mapper;
    this.clock = clock;
  }

  @Scheduled(cron = "${farmlink.batch.cron}")
  public void runYesterday() {
    run(yesterday());
  }

  @Scheduled(cron = "${farmlink.batch.retry-cron}")
  public void retryYesterdayIfIncomplete() {
    LocalDate yesterday = yesterday();
    LastDailyExecution last = mapper.findLast(DailyBatchLauncher.JOB_NAME, yesterday.toString());
    if (last == null || last.status() != BatchStatus.COMPLETED) {
      run(yesterday);
    }
  }

  private LocalDate yesterday() {
    return LocalDate.now(clock).minusDays(1);
  }

  private void run(LocalDate targetDate) {
    try {
      launcher.run(targetDate);
    } catch (BusinessException e) {
      if (e.errorCode() != ErrorCode.INVALID_STATE) {
        throw e;
      }
      log.warn("실행 중인 일일 배치가 있어 스케줄 실행을 건너뜁니다. targetDate={}", targetDate);
    }
  }
}
