package com.farmlink.batch;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchScheduler;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DailyBatchSchedulerTest {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-03-31T15:10:00Z"), ZoneId.of("Asia/Seoul"));

  private final DailyBatchLauncher launcher = mock(DailyBatchLauncher.class);
  private final DailyBatchScheduler scheduler = new DailyBatchScheduler(launcher, FIXED);

  @Test
  @DisplayName(
      "[BAT-01] Clock이 2031-04-01 00:10(Asia/Seoul)으로 고정되면 스케줄 실행은 어제인 2031-03-31로 run을 부른다")
  void runsWithYesterday() {
    scheduler.runYesterday();

    verify(launcher).run(LocalDate.of(2031, 3, 31));
  }

  @Test
  @DisplayName("[BAT-01] 자동 재실행 스케줄은 어제인 2031-03-31로 runIfIncomplete를 부른다")
  void retryCallsRunIfIncompleteWithYesterday() {
    scheduler.retryYesterdayIfIncomplete();

    verify(launcher).runIfIncomplete(LocalDate.of(2031, 3, 31));
  }
}
