package com.farmlink.batch.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchScheduler {

  private static final Logger log = LoggerFactory.getLogger(DailyBatchScheduler.class);

  private final DailyBatchLauncher launcher;
  private final Clock clock;
  private final boolean scheduled;

  public DailyBatchScheduler(
      DailyBatchLauncher launcher, Clock clock, @Value("${farmlink.batch.cron}") String cron) {
    this.launcher = launcher;
    this.clock = clock;
    this.scheduled = !Scheduled.CRON_DISABLED.equals(cron);
  }

  @Scheduled(cron = "${farmlink.batch.cron}")
  @Scheduled(cron = "${farmlink.batch.retry-cron}")
  public void runMissing() {
    LocalDate yesterday = LocalDate.now(clock).minusDays(1);
    try {
      List<LocalDate> started = launcher.runMissing(yesterday);
      if (!started.isEmpty()) {
        log.info("일일 배치를 시작합니다. targetDates={}", started);
      }
    } catch (BusinessException e) {
      if (e.errorCode() != ErrorCode.INVALID_STATE) {
        throw e;
      }
      log.warn("실행 중인 일일 배치가 있어 스케줄 실행을 건너뜁니다. targetDate={}", yesterday);
    }
  }

  @EventListener(ApplicationReadyEvent.class)
  public void runMissingOnStart() {
    if (!scheduled) {
      return;
    }
    try {
      runMissing();
    } catch (RuntimeException e) {
      log.error("기동 때 일일 배치를 시작하지 못했습니다. 다음 스케줄에서 다시 채웁니다.", e);
    }
  }
}
