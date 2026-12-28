package com.farmlink.batch.config;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchSuccessSignal;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;

class DailyJobExecutionListenerTest {

  private static final LocalDate TARGET = LocalDate.of(2031, 7, 31);

  private final DailyBatchSuccessSignal signal = mock(DailyBatchSuccessSignal.class);
  private final DailyJobExecutionListener listener = new DailyJobExecutionListener(signal);

  @Test
  @DisplayName("[BAT-01] 일 배치가 COMPLETED면 그 기준일로 성공 신호를 보낸다")
  void completedSendsSignal() {
    listener.afterJob(execution(BatchStatus.COMPLETED));

    verify(signal).send(TARGET);
  }

  @ParameterizedTest
  @EnumSource(
      value = BatchStatus.class,
      names = {"FAILED", "STOPPED", "UNKNOWN"})
  @DisplayName("[BAT-01] 일 배치가 COMPLETED가 아니면 성공 신호를 보내지 않는다")
  void incompleteDoesNotSendSignal(BatchStatus status) {
    listener.afterJob(execution(status));

    verify(signal, never()).send(any());
  }

  private static JobExecution execution(BatchStatus status) {
    JobExecution execution =
        new JobExecution(
            1L,
            new JobInstance(1L, DailyBatchLauncher.JOB_NAME),
            new JobParametersBuilder()
                .addLocalDate(DailyBatchLauncher.TARGET_DATE, TARGET)
                .toJobParameters());
    execution.setStatus(status);
    return execution;
  }
}
