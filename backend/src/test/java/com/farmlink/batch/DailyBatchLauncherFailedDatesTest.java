package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.batch.domain.LastDailyExecution;
import com.farmlink.batch.mapper.BatchExecutionMapper;
import com.farmlink.batch.service.DailyBatchLauncher;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;

class DailyBatchLauncherFailedDatesTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final BatchExecutionMapper mapper = mock(BatchExecutionMapper.class);
  private final DailyBatchLauncher launcher =
      new DailyBatchLauncher(
          mock(JobOperator.class), mock(JobRepository.class), mock(Job.class), mapper, CLOCK);

  @Test
  @DisplayName("[BAT-01] 실패한 기준일은 Clock의 오늘을 기준으로 어제부터 7일 앞까지만 앞 날짜부터 돌려준다")
  void failedDatesWithinWindowOfClock() {
    when(mapper.findFirstTargetDate(DailyBatchLauncher.JOB_NAME))
        .thenReturn(LocalDate.of(2031, 1, 1));
    for (String date : new String[] {"2031-03-24", "2031-03-25", "2031-03-31", "2031-04-01"}) {
      when(mapper.findLast(DailyBatchLauncher.JOB_NAME, date))
          .thenReturn(new LastDailyExecution(BatchStatus.FAILED, 0));
    }

    assertThat(launcher.failedDates().targetDates())
        .containsExactly(LocalDate.of(2031, 3, 25), LocalDate.of(2031, 3, 31));
  }
}
