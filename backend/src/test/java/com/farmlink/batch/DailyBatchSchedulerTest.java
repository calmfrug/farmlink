package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchScheduler;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class DailyBatchSchedulerTest {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-03-31T15:10:00Z"), ZoneId.of("Asia/Seoul"));
  private static final String CRON = "0 10 0 * * *";

  private final DailyBatchLauncher launcher = mock(DailyBatchLauncher.class);

  @Test
  @DisplayName(
      "[BAT-01] Clock이 2031-04-01 00:10(Asia/Seoul)으로 고정되면 스케줄 실행은 어제인 2031-03-31까지 빠진 날짜를 채운다")
  void runsMissingUntilYesterday() {
    new DailyBatchScheduler(launcher, FIXED, CRON).runMissing();

    verify(launcher).runMissing(LocalDate.of(2031, 3, 31));
  }

  @Test
  @DisplayName("[BAT-01] 배치 스케줄이 켜져 있으면 기동할 때 어제인 2031-03-31까지 빠진 날짜를 채운다")
  void runsMissingOnStart() {
    new DailyBatchScheduler(launcher, FIXED, CRON).runMissingOnStart();

    verify(launcher).runMissing(LocalDate.of(2031, 3, 31));
  }

  @Test
  @DisplayName("[BAT-01] 기동 때 빠진 날짜 채우기가 예외를 던져도 기동 메서드는 예외 없이 ERROR 로그만 남긴다")
  void startFailureDoesNotStopApplication(CapturedOutput output) {
    when(launcher.runMissing(any())).thenThrow(new IllegalStateException("JobRepository 오류"));

    assertThatCode(() -> new DailyBatchScheduler(launcher, FIXED, CRON).runMissingOnStart())
        .doesNotThrowAnyException();

    assertThat(output.getOut())
        .containsPattern("ERROR .*DailyBatchScheduler --? 기동 때 일일 배치를 시작하지 못했습니다");
  }

  @Test
  @DisplayName("[BAT-01] 배치 스케줄이 꺼져 있으면(cron = \"-\") 기동할 때 배치를 돌리지 않는다")
  void doesNotRunOnStartWhenScheduleIsDisabled() {
    new DailyBatchScheduler(launcher, FIXED, "-").runMissingOnStart();

    verifyNoInteractions(launcher);
  }
}
