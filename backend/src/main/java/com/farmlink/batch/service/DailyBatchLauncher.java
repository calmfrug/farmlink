package com.farmlink.batch.service;

import com.farmlink.batch.domain.BatchExecutionRow;
import com.farmlink.batch.domain.BatchExecutionStatus;
import com.farmlink.batch.domain.BatchStepRow;
import com.farmlink.batch.domain.LastDailyExecution;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.dto.BatchFailedDates;
import com.farmlink.batch.dto.BatchStepItem;
import com.farmlink.batch.mapper.BatchExecutionMapper;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobExecutionException;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DailyBatchLauncher {

  public static final String JOB_NAME = "dailyJob";
  public static final String TARGET_DATE = "targetDate";
  public static final String RERUN = "rerun";
  public static final int MISSING_DAYS = 7;

  private static final String TARGET_DATE_MESSAGE = "기준일은 오늘보다 앞 날짜로 고르세요.";

  private final JobOperator jobOperator;
  private final JobRepository jobRepository;
  private final Job dailyJob;
  private final BatchExecutionMapper mapper;
  private final Clock clock;

  public DailyBatchLauncher(
      JobOperator jobOperator,
      JobRepository jobRepository,
      Job dailyJob,
      BatchExecutionMapper mapper,
      Clock clock) {
    this.jobOperator = jobOperator;
    this.jobRepository = jobRepository;
    this.dailyJob = dailyJob;
    this.mapper = mapper;
    this.clock = clock;
  }

  public BatchExecutionItem run(LocalDate targetDate) {
    validateTargetDate(targetDate);
    JobExecution execution;
    synchronized (this) {
      execution = startLocked(targetDate);
    }
    return new BatchExecutionItem(
        execution.getId(),
        targetDate,
        BatchExecutionStatus.STARTED,
        toOffset(execution.getCreateTime()),
        null,
        List.of());
  }

  public List<LocalDate> runMissing(LocalDate lastDate) {
    validateTargetDate(lastDate);
    synchronized (this) {
      requireNoRunningJob();
      List<LocalDate> started = new ArrayList<>();
      for (LocalDate date = firstDateToCheck(lastDate);
          !date.isAfter(lastDate);
          date = date.plusDays(1)) {
        LastDailyExecution last = mapper.findLast(JOB_NAME, date.toString());
        if (last == null || last.status() != BatchStatus.COMPLETED) {
          start(parametersFor(date, last == null ? 0 : last.nextRerun()));
          started.add(date);
        }
      }
      return started;
    }
  }

  @Transactional(readOnly = true)
  public BatchFailedDates failedDates() {
    LocalDate yesterday = LocalDate.now(clock).minusDays(1);
    return new BatchFailedDates(
        firstDateToCheck(yesterday)
            .datesUntil(yesterday.plusDays(1))
            .filter(this::failed)
            .toList());
  }

  private boolean failed(LocalDate date) {
    LastDailyExecution last = mapper.findLast(JOB_NAME, date.toString());
    return last != null && BatchExecutionStatus.from(last.status()) == BatchExecutionStatus.FAILED;
  }

  private LocalDate firstDateToCheck(LocalDate lastDate) {
    LocalDate windowStart = lastDate.minusDays(MISSING_DAYS - 1L);
    LocalDate firstRun = mapper.findFirstTargetDate(JOB_NAME);
    if (firstRun == null) {
      return lastDate;
    }
    return firstRun.isAfter(windowStart) ? firstRun : windowStart;
  }

  private void validateTargetDate(LocalDate targetDate) {
    if (!targetDate.isBefore(LocalDate.now(clock))) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT,
          ErrorCode.INVALID_INPUT.message(),
          List.of(new FieldError(TARGET_DATE, TARGET_DATE_MESSAGE)));
    }
  }

  private JobExecution startLocked(LocalDate targetDate) {
    requireNoRunningJob();
    LastDailyExecution last = mapper.findLast(JOB_NAME, targetDate.toString());
    long rerun = last == null ? 0 : last.nextRerun();
    return start(parametersFor(targetDate, rerun));
  }

  private void requireNoRunningJob() {
    if (!jobRepository.findRunningJobExecutions(JOB_NAME).isEmpty()) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }

  @Transactional(readOnly = true)
  public PageResponse<BatchExecutionItem> listExecutions(PageRequest page) {
    List<BatchExecutionRow> rows = mapper.findExecutions(JOB_NAME, page.size(), page.offset());
    Map<Long, List<BatchStepItem>> steps = stepsOf(rows);
    List<BatchExecutionItem> content =
        rows.stream()
            .map(row ->
                new BatchExecutionItem(
                    row.id(),
                    row.targetDate(),
                    BatchExecutionStatus.from(row.status()),
                    toOffset(row.createTime()),
                    toOffset(row.endTime()),
                    steps.getOrDefault(row.id(), List.of())))
            .toList();
    return PageResponse.of(content, page, () -> mapper.countExecutions(JOB_NAME));
  }

  private JobParameters parametersFor(LocalDate targetDate, long rerun) {
    return new JobParametersBuilder()
        .addLocalDate(TARGET_DATE, targetDate)
        .addLong(RERUN, rerun)
        .toJobParameters();
  }

  private JobExecution start(JobParameters parameters) {
    try {
      return jobOperator.start(dailyJob, parameters);
    } catch (JobExecutionException e) {
      throw new IllegalStateException("일일 Job을 시작하지 못했습니다. parameters=" + parameters, e);
    }
  }

  private Map<Long, List<BatchStepItem>> stepsOf(List<BatchExecutionRow> rows) {
    if (rows.isEmpty()) {
      return Map.of();
    }
    List<Long> ids = rows.stream().map(BatchExecutionRow::id).toList();
    return mapper.findSteps(ids).stream()
        .collect(
            Collectors.groupingBy(
                BatchStepRow::jobExecutionId,
                Collectors.mapping(
                    step ->
                        new BatchStepItem(
                            step.name(),
                            BatchExecutionStatus.from(step.status()),
                            step.readCount(),
                            step.writeCount(),
                            step.skipCount()),
                    Collectors.toList())));
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    if (time == null) {
      return null;
    }
    return time.truncatedTo(ChronoUnit.SECONDS).atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
