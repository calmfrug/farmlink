package com.farmlink.batch.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchScheduler {

  private static final Logger log = LoggerFactory.getLogger(DailyBatchScheduler.class);

  private final DailyBatchLauncher launcher;
  private final Clock clock;

  public DailyBatchScheduler(DailyBatchLauncher launcher, Clock clock) {
    this.launcher = launcher;
    this.clock = clock;
  }

  @Scheduled(cron = "${farmlink.batch.cron}")
  public void runYesterday() {
    run(yesterday(), launcher::run);
  }

  @Scheduled(cron = "${farmlink.batch.retry-cron}")
  public void retryYesterdayIfIncomplete() {
    run(yesterday(), launcher::runIfIncomplete);
  }

  private LocalDate yesterday() {
    return LocalDate.now(clock).minusDays(1);
  }

  private void run(LocalDate targetDate, Consumer<LocalDate> action) {
    try {
      action.accept(targetDate);
    } catch (BusinessException e) {
      if (e.errorCode() != ErrorCode.INVALID_STATE) {
        throw e;
      }
      log.warn("실행 중인 일일 배치가 있어 스케줄 실행을 건너뜁니다. targetDate={}", targetDate);
    }
  }
}
