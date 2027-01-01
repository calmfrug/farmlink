package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.notification.domain.NotificationType;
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
import org.mockito.Mockito;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;

class AttendanceNoticeBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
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
    poster = MemberFixture.insert(jdbc, passwordEncoder, "anb-poster@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(spiedApplicationService());
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'anb-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-19) 마지막 작업일 + 2일 = targetDate이고 PENDING 근무 1일이 남은 ACCEPTED 지원은 배치 실행 뒤 구인자에게 AUTO_ATTENDANCE_SOON이 한 건 생기고 applicationId가 그 지원이며 ATTENDANCE_NOTICE readCount·writeCount가 1이다")
  void dueSoonApplicationNotifiesPoster() {
    long worker = worker();
    long job = job(List.of(TARGET.minusDays(3), TARGET.minusDays(2)));
    long application = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    WorkScheduleFixture.attended(jdbc, application, worker, TARGET.minusDays(3), "POSTER");
    WorkScheduleFixture.pending(jdbc, application, worker, TARGET.minusDays(2));

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(soonNotifications())
        .singleElement()
        .satisfies(n ->
            assertThat(n)
                .containsEntry("member_id", poster)
                .containsEntry("application_id", application)
                .containsEntry("job_post_id", job)
                .satisfies(row -> assertThat((String) row.get("message")).contains("사과 수확 일손")));
    assertThat(noticeStep(execution.getId()))
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 이틀을 건너뛴 뒤 빠진 날짜를 채우면 앞 날짜의 대상은 하루 뒤라는 예고 대신 자동 출근 결과 알림을 한 건 받는다")
  void missingDatesNotifyResultInsteadOfLateNotice() {
    long application = accepted(List.of(TARGET.minusDays(3)));
    assertThat(launcher.run(TARGET.minusDays(2))).isNotNull();
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    assertThat(launcher.runMissing(TARGET)).containsExactly(TARGET.minusDays(1), TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    assertThat(soonNotifications()).isEmpty();
    assertThat(resultNotifications())
        .singleElement()
        .satisfies(n ->
            assertThat(n)
                .containsEntry("member_id", poster)
                .containsEntry("application_id", application)
                .containsEntry(
                    "message", "\"사과 수확 일손\" 공고에 처리하지 않은 근무가 있어 자동으로 출근 처리했습니다. 지원자 관리에서 확인하세요."));
    assertThat(pendingScheduleCount(application)).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, application))
        .isEqualTo("COMPLETED");
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 앞 날짜의 사슬이 예고 전에 실패하면 다음 날짜의 자동 출근이 구인자에게 결과 알림을 한 건 만든다")
  void autoAttendanceWithoutNoticeNotifiesResult() {
    long application = accepted(List.of(TARGET.minusDays(3)));
    doThrow(new IllegalStateException("COMPLETE_POSTS 앞 사슬 실패"))
        .when(spiedApplicationService())
        .findAutoAttendTargets(TARGET.minusDays(1));
    launcher.run(TARGET.minusDays(1));
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    assertThat(soonNotifications()).isEmpty();

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(pendingScheduleCount(application)).isZero();
    assertThat(resultNotifications())
        .singleElement()
        .satisfies(n -> assertThat(n).containsEntry("application_id", application));
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 예고를 받은 지원과 처리하지 않은 근무가 없는 지원은 자동 출근 뒤 결과 알림이 없다")
  void noticedOrFullyCheckedApplicationsGetNoResult() {
    long noticed = accepted(List.of(TARGET.minusDays(3)));
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, application_id, dedupe_key,"
            + " created_at) VALUES (?, 'AUTO_ATTENDANCE_SOON', '예고', ?, ?, ?)",
        poster,
        noticed,
        "AUTO_ATTENDANCE_SOON:" + noticed,
        TARGET.atTime(9, 0));
    long worker = worker();
    long job = job(List.of(TARGET.minusDays(3)));
    long checked = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    WorkScheduleFixture.attended(jdbc, checked, worker, TARGET.minusDays(3), "POSTER");

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForList(
                "SELECT status FROM job_application WHERE id IN (?, ?)",
                String.class,
                noticed,
                checked))
        .containsOnly("COMPLETED");
    assertThat(resultNotifications()).isEmpty();
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-19) 내린 공고(HIDDEN)에 남은 ACCEPTED 지원에 PENDING 근무가 있으면 배치 실행 뒤 구인자에게 AUTO_ATTENDANCE_SOON이 한 건 생긴다")
  void hiddenPostApplicationNotifiesPoster() {
    long worker = worker();
    long job = job(List.of(TARGET.minusDays(3), TARGET.minusDays(2)));
    long application = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    WorkScheduleFixture.disputed(jdbc, application, worker, poster, TARGET.minusDays(3));
    WorkScheduleFixture.pending(jdbc, application, worker, TARGET.minusDays(2));
    jdbc.update("UPDATE job_post SET status = 'HIDDEN' WHERE id = ?", job);

    runAndWait();

    assertThat(soonNotifications())
        .extracting(n -> n.get("application_id"))
        .containsExactly(application);
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-19) 마지막 작업일 + 1일 = targetDate와 + 3일 = targetDate인 지원은 각각 배치 실행 뒤 AUTO_ATTENDANCE_SOON이 생기지 않는다")
  void boundaryDatesDoNotNotify() {
    long plusOne = accepted(List.of(TARGET.minusDays(1)));
    long plusThree = accepted(List.of(TARGET.minusDays(3)));
    doReturn(List.of()).when(spiedApplicationService()).findAutoAttendTargets(any());

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(pendingScheduleCount(plusOne)).isEqualTo(1);
    assertThat(pendingScheduleCount(plusThree)).isEqualTo(1);
    assertThat(soonNotifications()).isEmpty();
    assertThat(noticeStep(execution.getId()))
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 근무가 모두 ATTENDED·NO_SHOW이고 이의 기한을 기다리는 지원은 배치 실행 뒤 알림이 없다")
  void noPendingScheduleDoesNotNotify() {
    long worker = worker();
    long job = job(List.of(TARGET.minusDays(3), TARGET.minusDays(2)));
    long application = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    WorkScheduleFixture.attended(jdbc, application, worker, TARGET.minusDays(3), "POSTER");
    WorkScheduleFixture.noShow(jdbc, application, worker, TARGET.minusDays(2));

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(soonNotifications()).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] (E-19) CANCELED·COMPLETED 지원은 배치 실행 뒤 알림이 없다")
  void canceledAndCompletedDoNotNotify() {
    long canceled = accepted(List.of(TARGET.minusDays(2)));
    long completed = accepted(List.of(TARGET.minusDays(2)));
    jdbc.update(
        "UPDATE job_application SET status = 'CANCELED', canceled_by = 'APPLICANT' WHERE id = ?",
        canceled);
    jdbc.update("UPDATE job_application SET status = 'COMPLETED' WHERE id = ?", completed);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(soonNotifications()).isEmpty();
  }

  @Test
  @DisplayName(
      "[NOT-02] 구인자가 다른 지원 여러 건이 각자 구인자에게 AUTO_ATTENDANCE_SOON을 받고 dedupe_key가 AUTO_ATTENDANCE_SOON:{지원 id}이며 notice step 처리 건수가 2다")
  void multipleApplicationsNotifyEachPosterWithDedupeKey() {
    long otherPoster =
        MemberFixture.insert(jdbc, passwordEncoder, "anb-other-poster@farm.com", "USER", "ACTIVE");
    long job1 = job(List.of(TARGET.minusDays(3), TARGET.minusDays(2)));
    long job2 = job(otherPoster, List.of(TARGET.minusDays(3), TARGET.minusDays(2)));
    long application1 = accepted(job1, worker(), List.of(TARGET.minusDays(2)));
    long application2 = accepted(job2, worker(), List.of(TARGET.minusDays(2)));

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(soonNotifications())
        .extracting(
            n -> n.get("application_id"),
            n -> n.get("member_id"),
            n -> n.get("job_post_id"),
            n -> n.get("dedupe_key"))
        .containsExactlyInAnyOrder(
            tuple(application1, poster, job1, "AUTO_ATTENDANCE_SOON:" + application1),
            tuple(application2, otherPoster, job2, "AUTO_ATTENDANCE_SOON:" + application2));
    assertThat(noticeStep(execution.getId()))
        .containsEntry("READ_COUNT", 2L)
        .containsEntry("WRITE_COUNT", 2L);
  }

  @Test
  @DisplayName("[NOT-02] 일부 지원에 이미 같은 dedupe_key의 알림이 있으면 나머지 지원만 알림을 만들고 notice step 처리 건수가 1이다")
  void existingDedupeKeySkipsOnlyThatApplication() {
    long job1 = job(List.of(TARGET.minusDays(3), TARGET.minusDays(2)));
    long job2 = job(List.of(TARGET.minusDays(3), TARGET.minusDays(2)));
    long application1 = accepted(job1, worker(), List.of(TARGET.minusDays(2)));
    long application2 = accepted(job2, worker(), List.of(TARGET.minusDays(2)));
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, job_post_id, application_id,"
            + " dedupe_key, created_at) VALUES (?, 'AUTO_ATTENDANCE_SOON', ?, ?, ?, ?, ?)",
        poster,
        "기존 알림",
        job1,
        application1,
        "AUTO_ATTENDANCE_SOON:" + application1,
        TARGET.atTime(9, 0));

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(soonNotifications())
        .extracting(n -> n.get("application_id"), n -> n.get("message"), n -> n.get("dedupe_key"))
        .containsExactlyInAnyOrder(
            tuple(application1, "기존 알림", "AUTO_ATTENDANCE_SOON:" + application1),
            tuple(
                application2,
                NotificationType.AUTO_ATTENDANCE_SOON.message("사과 수확 일손"),
                "AUTO_ATTENDANCE_SOON:" + application2));
    assertThat(noticeStep(execution.getId()))
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
  }

  @Test
  @DisplayName(
      "[BAT-01] 한 번 COMPLETED된 targetDate를 같은 targetDate로 다시 실행하면 AUTO_ATTENDANCE_SOON 행 수가 그대로이고 ATTENDANCE_NOTICE writeCount가 0이다")
  void rerunDoesNotDuplicateNotification() {
    accepted(List.of(TARGET.minusDays(2)));
    JobExecution first = runAndWait();
    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(soonNotifications()).hasSize(1);

    JobExecution second = runAndWait();

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(soonNotifications()).hasSize(1);
    assertThat(noticeStep(second.getId()))
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName(
      "[BAT-01] noticeAutoAttendance가 예외를 던지면 Job이 FAILED이고 COMPLETE_POSTS가 실행되지 않으며, 정상으로 돌린 뒤 다시 실행하면 ATTENDANCE_NOTICE부터 돈다")
  void noticeFailureFailsJobAndRestartResumesFromNotice() {
    accepted(List.of(TARGET.minusDays(2)));
    doThrow(new IllegalStateException("E-19 알림 실패"))
        .doCallRealMethod()
        .when(spiedApplicationService())
        .noticeAutoAttendance(any());

    JobExecution failed = runAndWait();

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(noticeStep(failed.getId())).containsEntry("STATUS", "FAILED");
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
            "ATTENDANCE_NOTICE",
            "GRADE",
            "STATS",
            "RESTORE_BLINDED",
            "REMIND_WORK",
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
    assertThat(soonNotifications()).isEmpty();

    JobExecution restarted = runAndWait();

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId()))
        .containsExactly("ATTENDANCE_NOTICE", "COMPLETE_POSTS", "RETRY_EXPIRE_APPLICATIONS");
    assertThat(soonNotifications()).hasSize(1);
  }

  private ApplicationService spiedApplicationService() {
    return AopTestUtils.getUltimateTargetObject(applicationService);
  }

  private long worker() {
    workerSeq++;
    return MemberFixture.insert(
        jdbc, passwordEncoder, "anb-worker" + workerSeq + "@farm.com", "USER", "ACTIVE");
  }

  private long job(List<LocalDate> workDates) {
    return job(poster, workDates);
  }

  private long job(long posterId, List<LocalDate> workDates) {
    long job = JobFixture.insert(jdbc, posterId, "CLOSED", CREATED_AT, workDates);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", job);
    return job;
  }

  private long accepted(List<LocalDate> workDates) {
    return accepted(job(workDates), worker(), workDates);
  }

  private long accepted(long job, long worker, List<LocalDate> workDates) {
    long application = ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    for (LocalDate date : workDates) {
      WorkScheduleFixture.pending(jdbc, application, worker, date);
    }
    return application;
  }

  private JobExecution runAndWait() {
    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private List<Map<String, Object>> soonNotifications() {
    return jdbc.queryForList(
        "SELECT member_id, application_id, job_post_id, message, dedupe_key FROM notification"
            + " WHERE type = 'AUTO_ATTENDANCE_SOON'");
  }

  private List<Map<String, Object>> resultNotifications() {
    return jdbc.queryForList(
        "SELECT member_id, application_id, message FROM notification"
            + " WHERE type = 'AUTO_ATTENDED'");
  }

  private int pendingScheduleCount(long applicationId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM work_schedule WHERE application_id = ? AND attendance = 'PENDING'",
        Integer.class,
        applicationId);
  }

  private Map<String, Object> noticeStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'ATTENDANCE_NOTICE'",
        executionId);
  }
}
