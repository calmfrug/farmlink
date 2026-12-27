package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@ExtendWith(OutputCaptureExtension.class)
class AutoAttendanceDisputeBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-04-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDate DUE_LAST = LocalDate.of(2031, 3, 28);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  private long poster;
  private int workerSeq;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "aad-poster@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'aad-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 1일 ATTENDED, 1일 출근을 신고한 NO_SHOW인 지원은 마지막 작업일 + 3일과 노쇼 처리한 날 + 3일이 모두 targetDate면 배치가 NO_SHOW를 확정하고 COMPLETED, 정산 work_days 1, finished_at은 Clock 시각이다")
  void reportedNoShowIsConfirmedByBatch() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, List.of(DUE_LAST.minusDays(1), DUE_LAST));
    WorkScheduleFixture.attended(jdbc, application, worker, DUE_LAST.minusDays(1), "POSTER");
    WorkScheduleFixture.reportedNoShow(
        jdbc, application, worker, DUE_LAST, "SELF", DUE_LAST.atTime(23, 59, 59));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(schedules(application))
        .extracting(s -> s.get("attendance"))
        .containsExactly("ATTENDED", "NO_SHOW");
    assertThat(application(application))
        .containsEntry("status", "COMPLETED")
        .containsEntry("finished_at", NOW);
    assertThat(settlements(application))
        .singleElement()
        .satisfies(s -> assertThat(s).containsEntry("work_days", 1));
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 근무가 모두 이의 기한이 지난 NO_SHOW인 지원은 같은 targetDate에 배치 실행 뒤 NO_SHOW로 끝나고 정산이 없다")
  void allReportedNoShowEndsAsNoShow() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, List.of(DUE_LAST));
    WorkScheduleFixture.reportedNoShow(
        jdbc, application, worker, DUE_LAST, "SELF", DUE_LAST.atTime(10, 0));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(application))
        .containsEntry("status", "NO_SHOW")
        .containsEntry("finished_at", NOW);
    assertThat(settlements(application)).isEmpty();
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 마지막 작업일 다음 날 노쇼로 처리한 이의 가능 근무가 있으면 마지막 작업일 + 3일 배치는 PENDING만 ATTENDED(SYSTEM)로 바꾸고 지원을 끝내지 않으며, 이의 기한이 지난 다음 날 배치가 COMPLETED로 끝내고 정산을 만든다")
  void disputableKeepsApplicationOpenUntilItsDeadline() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, List.of(DUE_LAST.minusDays(1), DUE_LAST));
    WorkScheduleFixture.reportedNoShow(
        jdbc,
        application,
        worker,
        DUE_LAST.minusDays(1),
        "SELF",
        DUE_LAST.plusDays(1).atStartOfDay());
    WorkScheduleFixture.pending(jdbc, application, worker, DUE_LAST);

    JobExecution first = runAndWait(TARGET);

    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(first.getId())).containsEntry("WRITE_SKIP_COUNT", 0L);
    assertThat(schedules(application))
        .extracting(s -> s.get("attendance") + "/" + s.get("checked_by"))
        .containsExactly("NO_SHOW/POSTER", "ATTENDED/SYSTEM");
    assertThat(application(application))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("finished_at", null);
    assertThat(settlements(application)).isEmpty();

    doReturn(NEXT_DAY.instant()).when(clock).instant();
    JobExecution second = runAndWait(TARGET.plusDays(1));

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(application(application)).containsEntry("status", "COMPLETED");
    assertThat(settlements(application))
        .singleElement()
        .satisfies(s -> assertThat(s).containsEntry("work_days", 1));
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-01) 이의 가능 근무만 남은 지원은 이의 기한이 지나기 전에는 대상이 아니라 AUTO_ATTENDANCE readCount가 0이다")
  void disputableOnlyApplicationIsNotATarget() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, List.of(DUE_LAST));
    WorkScheduleFixture.reportedNoShow(
        jdbc, application, worker, DUE_LAST, "SELF", DUE_LAST.plusDays(1).atStartOfDay());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(execution.getId())).containsEntry("READ_COUNT", 0L);
    assertThat(application(application)).containsEntry("status", "ACCEPTED");
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) DISPUTED 1일과 PENDING 1일이 있는 지원은 배치 실행 뒤 PENDING이 ATTENDED(SYSTEM)가 되고 DISPUTED는 그대로이며 지원은 ACCEPTED, 정산은 없다")
  void disputedKeepsApplicationOpen() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, List.of(DUE_LAST.minusDays(1), DUE_LAST));
    WorkScheduleFixture.disputed(jdbc, application, worker, poster, DUE_LAST.minusDays(1));
    WorkScheduleFixture.pending(jdbc, application, worker, DUE_LAST);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(schedules(application))
        .extracting(s -> s.get("attendance") + "/" + s.get("checked_by"))
        .containsExactly("DISPUTED/POSTER", "ATTENDED/SYSTEM");
    assertThat(application(application))
        .containsEntry("status", "ACCEPTED")
        .containsEntry("finished_at", null);
    assertThat(settlements(application)).isEmpty();
  }

  @Test
  @DisplayName(
      "[APP-04] (E-01) 내린 공고(HIDDEN)에 이의 중인 근무로 남은 ACCEPTED 지원도 배치 실행 뒤 PENDING이 ATTENDED(SYSTEM)가 된다")
  void hiddenPostApplicationIsATarget() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, List.of(DUE_LAST.minusDays(1), DUE_LAST));
    WorkScheduleFixture.disputed(jdbc, application, worker, poster, DUE_LAST.minusDays(1));
    WorkScheduleFixture.pending(jdbc, application, worker, DUE_LAST);
    jdbc.update(
        "UPDATE job_post SET status = 'HIDDEN'"
            + " WHERE id = (SELECT job_post_id FROM job_application WHERE id = ?)",
        application);

    JobExecution execution = runAndWait(TARGET);

    assertThat(step(execution.getId())).containsEntry("READ_COUNT", 1L);
    assertThat(schedules(application))
        .extracting(s -> s.get("attendance") + "/" + s.get("checked_by"))
        .containsExactly("DISPUTED/POSTER", "ATTENDED/SYSTEM");
  }

  @Test
  @DisplayName(
      "[BAT-01] 이의 중인 근무만 남은 지원은 같은 targetDate로 다시 실행하면 대상이 아니라 AUTO_ATTENDANCE readCount가 0이다")
  void disputedOnlyApplicationIsNotATarget() {
    long worker = worker();
    long application = acceptedWithoutSchedules(worker, List.of(DUE_LAST.minusDays(1), DUE_LAST));
    WorkScheduleFixture.disputed(jdbc, application, worker, poster, DUE_LAST.minusDays(1));
    WorkScheduleFixture.pending(jdbc, application, worker, DUE_LAST);
    JobExecution first = runAndWait(TARGET);
    assertThat(step(first.getId())).containsEntry("READ_COUNT", 1L);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(second.getId())).containsEntry("READ_COUNT", 0L);
    assertThat(application(application)).containsEntry("status", "ACCEPTED");
  }

  private long worker() {
    workerSeq++;
    return MemberFixture.insert(
        jdbc, passwordEncoder, "aad-worker" + workerSeq + "@farm.com", "USER", "ACTIVE");
  }

  private long acceptedWithoutSchedules(long worker, List<LocalDate> workDates) {
    long job = JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, workDates);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", job);
    return ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private Map<String, Object> application(long id) {
    return jdbc.queryForMap("SELECT status, finished_at FROM job_application WHERE id = ?", id);
  }

  private List<Map<String, Object>> schedules(long applicationId) {
    return jdbc.queryForList(
        "SELECT id, work_date, attendance, checked_by, checked_at FROM work_schedule"
            + " WHERE application_id = ? ORDER BY work_date",
        applicationId);
  }

  private List<Map<String, Object>> settlements(long applicationId) {
    return jdbc.queryForList(
        "SELECT id, status, work_days, amount, created_at FROM settlement WHERE application_id = ?",
        applicationId);
  }

  private Map<String, Object> step(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT, READ_SKIP_COUNT, PROCESS_SKIP_COUNT,"
            + " WRITE_SKIP_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'AUTO_ATTENDANCE'",
        executionId);
  }
}
