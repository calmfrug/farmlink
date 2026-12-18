package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.batch.config.DailyJob;
import com.farmlink.batch.domain.DailyStep;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.JobInterruptedException;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.ExecutionContext;

class DailyJobTest {

  @Test
  @DisplayName("[BAT-01] Step이 UNKNOWN이면 뒤 Step을 실행하지 않고 바로 멈추며 Job도 UNKNOWN이다")
  void unknownStepStopsImmediatelyAndMarksJobUnknown() throws Exception {
    JobRepository repository = repository();
    List<String> executed = new ArrayList<>();
    List<Step> steps = new ArrayList<>();
    for (DailyStep name : DailyStep.values()) {
      BatchStatus status =
          name == DailyStep.EXPIRE_APPLICATIONS ? BatchStatus.UNKNOWN : BatchStatus.COMPLETED;
      steps.add(step(repository, name.name(), status, executed));
    }
    DailyJob job = new DailyJob("dailyJob", steps);
    job.setJobRepository(repository);
    JobExecution execution = execution();

    job.execute(execution);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.UNKNOWN);
    assertThat(executed)
        .containsExactly(DailyStep.CLOSE_RECRUITING.name(), DailyStep.EXPIRE_APPLICATIONS.name());
    for (DailyStep name : DailyStep.values()) {
      if (name != DailyStep.CLOSE_RECRUITING && name != DailyStep.EXPIRE_APPLICATIONS) {
        verify(steps.get(name.ordinal()), never()).execute(any());
      }
    }
  }

  @Test
  @DisplayName("[BAT-01] Step 실행 중 중지 요청이 오면 그대로 전파되어 뒤 Step 없이 Job이 STOPPED다")
  void interruptionPropagatesAndStopsJob() throws Exception {
    JobRepository repository = repository();
    List<String> executed = new ArrayList<>();
    Step stopping =
        step(
            repository,
            DailyStep.CLOSE_RECRUITING.name(),
            BatchStatus.COMPLETED,
            executed,
            new JobInterruptedException("중지"));
    Step second =
        step(repository, DailyStep.EXPIRE_APPLICATIONS.name(), BatchStatus.COMPLETED, executed);
    DailyJob job = new DailyJob("dailyJob", List.of(stopping, second));
    job.setJobRepository(repository);
    JobExecution execution = execution();

    job.execute(execution);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.STOPPED);
    assertThat(execution.getExitStatus().getExitCode()).isEqualTo(ExitStatus.STOPPED.getExitCode());
    assertThat(executed).containsExactly(DailyStep.CLOSE_RECRUITING.name());
    verify(second, never()).execute(any());
  }

  private JobRepository repository() {
    JobRepository repository = mock(JobRepository.class);
    when(repository.createStepExecution(anyString(), any(), any(ExecutionContext.class)))
        .thenAnswer(invocation ->
            new StepExecution(
                (String) invocation.getArgument(0), (JobExecution) invocation.getArgument(1)));
    return repository;
  }

  private Step step(
      JobRepository repository, String name, BatchStatus status, List<String> executed)
      throws Exception {
    return step(repository, name, status, executed, null);
  }

  private Step step(
      JobRepository repository,
      String name,
      BatchStatus status,
      List<String> executed,
      JobInterruptedException interruption)
      throws Exception {
    Step step = mock(Step.class);
    when(step.getName()).thenReturn(name);
    when(step.getStartLimit()).thenReturn(Integer.MAX_VALUE);
    doAnswer(
            invocation -> {
              executed.add(name);
              if (interruption != null) {
                throw interruption;
              }
              StepExecution stepExecution = invocation.getArgument(0);
              stepExecution.setStatus(status);
              stepExecution.setExitStatus(
                  status == BatchStatus.COMPLETED ? ExitStatus.COMPLETED : ExitStatus.UNKNOWN);
              return null;
            })
        .when(step)
        .execute(any());
    return step;
  }

  private JobExecution execution() {
    return new JobExecution(
        1L,
        new JobInstance(1L, "dailyJob"),
        new JobParametersBuilder()
            .addLocalDate("targetDate", java.time.LocalDate.of(2031, 3, 31))
            .toJobParameters());
  }
}
