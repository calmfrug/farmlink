package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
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

class RestoreBlindedBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-07-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-07-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 6, 30);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 6, 1, 9, 0);
  private static final LocalDateTime DUE = LocalDateTime.of(2031, 6, 23, 23, 59, 59);
  private static final LocalDateTime NOT_DUE = LocalDateTime.of(2031, 6, 24, 0, 0, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  private long poster;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "rbb-poster@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(spiedAdminStatsService());
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rbb-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] blinded_at의 날짜 + 7일 = targetDate인 가려진 공고는 일 배치 실행 뒤 blinded_at이 NULL이고 blind_cleared_at이 채워지며 구인자에게 JOB_UNBLINDED가 1건 생긴다")
  void dueBlindIsRestored() {
    long job = blinded("OPEN", DUE);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(column(job, "blinded_at")).isNull();
    assertThat(column(job, "blind_cleared_at")).isEqualTo(LocalDateTime.of(2031, 7, 1, 12, 0, 0));
    assertThat(unblindedCount(job)).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT member_id FROM notification WHERE type = 'JOB_UNBLINDED'", Long.class))
        .isEqualTo(poster);
  }

  @Test
  @DisplayName("[BAT-01] blinded_at의 날짜 + 6일 = targetDate인 가려진 공고는 일 배치 실행 뒤 그대로 가려져 있다")
  void deadlineBoundaryKeepsBlind() {
    long job = blinded("OPEN", NOT_DUE);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(column(job, "blinded_at")).isEqualTo(NOT_DUE);
    assertThat(column(job, "blind_cleared_at")).isNull();
    assertThat(unblindedCount(job)).isZero();
  }

  @Test
  @DisplayName("[BAT-01] 기한이 지난 가려진 공고 중 HIDDEN인 것은 일 배치 실행 뒤 바뀌지 않고 알림이 없다")
  void hiddenIsSkipped() {
    long job = blinded("HIDDEN", DUE);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(column(job, "blinded_at")).isEqualTo(DUE);
    assertThat(column(job, "blind_cleared_at")).isNull();
    assertThat(unblindedCount(job)).isZero();
  }

  @Test
  @DisplayName(
      "[BAT-01] 한 번 COMPLETED된 targetDate를 같은 targetDate로 다시 실행해도 JOB_UNBLINDED 알림 수가 그대로다")
  void rerunDoesNotNotifyAgain() {
    long job = blinded("OPEN", DUE);
    assertThat(runAndWait(TARGET).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(unblindedCount(job)).isEqualTo(1);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution rerun = runAndWait(TARGET);

    assertThat(rerun.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(unblindedCount(job)).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[BAT-01] 일 배치 실행 뒤 steps에서 RESTORE_BLINDED는 REMIND_WORK 바로 앞이고 readCount·writeCount가 다시 보이게 한 수와 같으며 대상이 없으면 0이다")
  void stepCountsAreRestoredCount() {
    blinded("OPEN", DUE);
    blinded("CLOSED", DUE.minusDays(1));
    blinded("HIDDEN", DUE);

    JobExecution execution = runAndWait(TARGET);

    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .endsWith(
            "RESTORE_BLINDED",
            "REMIND_WORK",
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
    assertThat(restoreStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 2L)
        .containsEntry("WRITE_COUNT", 2L);

    doReturn(NEXT_DAY.instant()).when(clock).instant();
    JobExecution empty = runAndWait(TARGET);

    assertThat(restoreStep(empty.getId()))
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @DisplayName(
      "[BAT-01] STATS가 실패해도 RESTORE_BLINDED부터 PURGE_NOTIFICATIONS까지는 돌아 글의 가림이 풀리고, 정상으로 돌려 다시 실행하면 같은 JobInstance에서 STATS만 재시작해 COMPLETED다")
  void statsFailureStillRunsRestoreAndRestartRunsStatsOnly() {
    long job = blinded("OPEN", DUE);
    doThrow(new IllegalStateException("통계 집계 실패"))
        .doCallRealMethod()
        .when(spiedAdminStatsService())
        .aggregate(any());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
            "ATTENDANCE_NOTICE",
            "COMPLETE_POSTS",
            "RETRY_EXPIRE_APPLICATIONS",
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
    assertThat(restoreStep(failed.getId())).containsEntry("STATUS", "COMPLETED");
    assertThat(column(job, "blinded_at")).isNull();

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId())).containsExactly("STATS");
  }

  @Test
  @DisplayName(
      "[BAT-01] 기한이 지난 가려진 공고 1건과 구직 글 1건이 있을 때 일 배치를 실행하면 둘 다 다시 보이고 RESTORE_BLINDED의 writeCount가 2다")
  void dueJobAndSeekerPostAreRestored() {
    long job = blinded("OPEN", DUE);
    long post = blindedSeekerPost(DUE);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(column(job, "blinded_at")).isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT blinded_at FROM seeker_post WHERE id = ?", LocalDateTime.class, post))
        .isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT blind_cleared_at FROM seeker_post WHERE id = ?", LocalDateTime.class, post))
        .isEqualTo(LocalDateTime.of(2031, 7, 1, 12, 0, 0));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'SEEKER_POST_UNBLINDED'"
                    + " AND member_id = ?",
                Integer.class,
                poster))
        .isEqualTo(1);
    assertThat(restoreStep(execution.getId()))
        .containsEntry("READ_COUNT", 2L)
        .containsEntry("WRITE_COUNT", 2L);
  }

  @Test
  @DisplayName("[BAT-01] 기한이 하루 모자란 가려진 구직 글은 일 배치를 실행해도 그대로 가려져 있다")
  void seekerPostOneDayShortStaysBlinded() {
    long post = blindedSeekerPost(NOT_DUE);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject(
                "SELECT blinded_at FROM seeker_post WHERE id = ?", LocalDateTime.class, post))
        .isEqualTo(NOT_DUE);
    assertThat(restoreStep(execution.getId())).containsEntry("WRITE_COUNT", 0L);
  }

  private long blindedSeekerPost(LocalDateTime blindedAt) {
    long id =
        SeekerPostFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TARGET.plusDays(10)));
    jdbc.update("UPDATE seeker_post SET blinded_at = ? WHERE id = ?", blindedAt, id);
    return id;
  }

  private AdminStatsService spiedAdminStatsService() {
    return AopTestUtils.getUltimateTargetObject(adminStatsService);
  }

  private long blinded(String status, LocalDateTime blindedAt) {
    long id = JobFixture.insert(jdbc, poster, status, CREATED_AT, List.of(TARGET.plusDays(10)));
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", blindedAt, id);
    return id;
  }

  private LocalDateTime column(long jobId, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM job_post WHERE id = ?", LocalDateTime.class, jobId);
  }

  private int unblindedCount(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE type = 'JOB_UNBLINDED' AND job_post_id = ?",
        Integer.class,
        jobId);
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private Map<String, Object> restoreStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'RESTORE_BLINDED'",
        executionId);
  }
}
