package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.batch.service.DailyBatchScheduler;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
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

class StatsBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-07-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-07-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 6, 30);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 6, 1, 9, 0);
  private static final LocalDateTime NEXT_DAY_START = LocalDateTime.of(2031, 7, 1, 0, 0);
  private static final Map<String, Object> ZERO =
      Map.of(
          "posted_count", 0,
          "headcount_sum", 0,
          "accepted_count", 0,
          "application_count", 0,
          "settlement_amount", 0L);

  @Autowired DailyBatchLauncher launcher;
  @Autowired DailyBatchScheduler scheduler;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  private long poster;
  private int workerSeq;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "stb-poster@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(spiedAdminStatsService());
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("UPDATE common_code SET use_yn = 'Y' WHERE group_code = 'REGION' AND code = '50'");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'stb-%@farm.com'");
  }

  @Test
  @DisplayName("[BAT-01] 이틀 동안 배치가 돌지 않은 뒤 빠진 날짜 채우기를 부르면 두 날의 통계가 채워지고, 두 날을 다시 돌려도 통계가 같다")
  void missingDatesFillStatsAndRerunKeepsThem() {
    assertThat(runAndWait(TARGET.minusDays(2)).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    job("OPEN", TARGET.minusDays(1), 3, 1);
    job("OPEN", TARGET, 5, 2);

    scheduler.runMissing();
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);

    assertThat(stats(TARGET.minusDays(1), "47"))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("posted_count", 1)
                .containsEntry("headcount_sum", 3)
                .containsEntry("accepted_count", 1));
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("posted_count", 1)
                .containsEntry("headcount_sum", 5)
                .containsEntry("accepted_count", 2));
    assertThat(statRowCount(TARGET.minusDays(1))).isEqualTo(regionCount());
    assertThat(statRowCount(TARGET)).isEqualTo(regionCount());
    List<Map<String, Object>> filled = allStats();

    assertThat(runAndWait(TARGET.minusDays(1)).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(runAndWait(TARGET).getStatus()).isEqualTo(BatchStatus.COMPLETED);

    assertThat(allStats()).isEqualTo(filled);
  }

  @Test
  @DisplayName(
      "[BAT-01] (E-09) 첫 작업일이 targetDate인 OPEN, CLOSED, COMPLETED 공고와 HIDDEN, CANCELED 공고(지역 47)가 있으면 aggregate(targetDate) 호출 뒤 지역 47 행의 posted_count, headcount_sum, accepted_count는 OPEN·CLOSED·COMPLETED 세 공고만 합친 값이다")
  void hiddenAndCanceledPostsAreNotCounted() {
    job("OPEN", TARGET, 3, 1);
    job("CLOSED", TARGET, 4, 4);
    job("COMPLETED", TARGET, 5, 2);
    job("HIDDEN", TARGET, 6, 0);
    job("CANCELED", TARGET, 8, 0);

    int regions = adminStatsService.aggregate(TARGET);

    assertThat((long) regions).isEqualTo(regionCount());
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("posted_count", 3)
                .containsEntry("headcount_sum", 12)
                .containsEntry("accepted_count", 7));
  }

  @Test
  @DisplayName(
      "[BAT-01] 첫 작업일이 targetDate 이전인 HIDDEN 공고는 일 배치(모집 마감·완료·통계) 실행 뒤 HIDDEN 그대로이고 daily_stat.posted_count에 세지 않는다")
  void hiddenPostIsUntouchedAndNotCounted() {
    long hidden = job("HIDDEN", TARGET, 3, 0);
    job("OPEN", TARGET, 5, 0);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, hidden))
        .isEqualTo("HIDDEN");
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("posted_count", 1));
  }

  @Test
  @DisplayName("[BAT-01] 첫 작업일이 targetDate + 1인 OPEN 공고는 배치 실행 뒤 targetDate 행에 들어가지 않는다")
  void postStartingNextDayIsNotCounted() {
    job("OPEN", TARGET, 3, 0);
    job("OPEN", TARGET.plusDays(1), 5, 0);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("posted_count", 1)
                .containsEntry("headcount_sum", 3)
                .containsEntry("accepted_count", 0));
  }

  @Test
  @DisplayName(
      "[BAT-01] applied_at이 targetDate 23:59:59인 지원과 targetDate + 1일 00:00인 지원 중 앞의 것만 공고의 region_code 행 application_count에 센다")
  void applicationsAreCountedByAppliedDateAndPostRegion() {
    long job = job("OPEN", TARGET.plusDays(10), 3, 0);
    jdbc.update("UPDATE job_post SET region_code = '43' WHERE id = ?", job);
    ApplicationFixture.insert(jdbc, job, worker(), "APPLIED", NEXT_DAY_START.minusSeconds(1));
    ApplicationFixture.insert(jdbc, job, worker(), "APPLIED", NEXT_DAY_START);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(stats(TARGET, "43"))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("application_count", 1));
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("application_count", 0));
  }

  @Test
  @DisplayName(
      "[BAT-01] created_at이 targetDate인 정산 2건, 전날 23:59:59 정산 1건, 다음 날 00:00 정산 1건이 있으면 settlement_amount는 targetDate 2건 금액 합이고 공고의 region_code 행에 들어간다")
  void settlementsAreSummedByCreatedDateAndPostRegion() {
    long job = job("COMPLETED", TARGET.minusDays(5), 3, 3);
    jdbc.update("UPDATE job_post SET region_code = '44' WHERE id = ?", job);
    settlement(job, 120000, 4, TARGET.atStartOfDay().minusSeconds(1));
    settlement(job, 120000, 1, TARGET.atTime(0, 0));
    settlement(job, 120000, 2, NEXT_DAY_START.minusSeconds(1));
    settlement(job, 120000, 3, NEXT_DAY_START);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(stats(TARGET, "44"))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("settlement_amount", 360000L)
                .containsEntry("posted_count", 0));
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("settlement_amount", 0L));
  }

  @Test
  @DisplayName("[BAT-01] 데이터가 없는 지역(11)과 use_yn = N인 지역(50)도 배치 실행 뒤 targetDate 행이 있고 값이 모두 0이다")
  void emptyAndInactiveRegionsHaveZeroRows() {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '50'");
    job("OPEN", TARGET, 3, 0);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(stats(TARGET, "11")).containsExactly(ZERO);
    assertThat(stats(TARGET, "50")).containsExactly(ZERO);
  }

  @Test
  @DisplayName("[BAT-01] 배치 실행 뒤 STATS의 readCount와 writeCount는 REGION 코드 전체 수와 같다 (D72)")
  void statsCountIsRegionCodeCount() {
    long regions = regionCount();

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(regions).isGreaterThan(0L);
    assertThat(statsStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", regions)
        .containsEntry("WRITE_COUNT", regions);
    assertThat(statRowCount(TARGET)).isEqualTo(regions);
  }

  @Test
  @DisplayName(
      "[BAT-01] targetDate 행이 있고 그 뒤 공고·지원·정산이 더해지면 같은 targetDate로 다시 실행했을 때 행 수는 지역 수 그대로이고 다섯 값이 모두 새로 계산한 값이다")
  void rerunOverwritesRows() {
    long first = job("OPEN", TARGET, 3, 1);
    JobExecution initial = runAndWait(TARGET);
    assertThat(initial.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("posted_count", 1)
                .containsEntry("application_count", 0)
                .containsEntry("settlement_amount", 0L));
    jdbc.update("UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ?", first);
    long second = job("COMPLETED", TARGET, 5, 2);
    ApplicationFixture.insert(jdbc, second, worker(), "APPLIED", TARGET.atTime(10, 0));
    settlement(second, 120000, 1, TARGET.atTime(18, 0));
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution rerun = runAndWait(TARGET);

    assertThat(rerun.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(rerun.getJobInstance().getId()).isNotEqualTo(initial.getJobInstance().getId());
    assertThat(statRowCount(TARGET)).isEqualTo(regionCount());
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("posted_count", 2)
                .containsEntry("headcount_sum", 8)
                .containsEntry("accepted_count", 5)
                .containsEntry("application_count", 1)
                .containsEntry("settlement_amount", 120000L));
  }

  @Test
  @DisplayName(
      "[BAT-01] aggregate가 예외를 던지면 STATS와 Job이 FAILED이고, 정상으로 돌린 뒤 다시 실행하면 STATS부터 다시 돌아 COMPLETED이고 지역 수만큼 행이 생긴다")
  void aggregateFailureFailsJobAndRestartRunsStatsOnly() {
    job("OPEN", TARGET, 3, 0);
    doThrow(new IllegalStateException("통계 집계 실패"))
        .doCallRealMethod()
        .when(spiedAdminStatsService())
        .aggregate(any());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(statsStep(failed.getId())).containsEntry("STATUS", "FAILED");
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .contains("RESTORE_BLINDED", "PURGE_WITHDRAWN");

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId())).containsExactly("STATS");
    assertThat(statsStep(restarted.getId())).containsEntry("STATUS", "COMPLETED");
    assertThat(statRowCount(TARGET)).isEqualTo(regionCount());
    assertThat(stats(TARGET, "47"))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("posted_count", 1));
  }

  @Test
  @DisplayName(
      "[ADM-02] 작업일 3일·모집 인원 2인 공고에서 날짜별 수락 인원이 2, 1, 0이면 집계 뒤 통계의 headcountSum은 6, acceptedCount는 3, matchRate는 50.0이다")
  void statsCountHeadcountAndAcceptedPerDate() {
    long id =
        JobFixture.insert(
            jdbc,
            poster,
            "OPEN",
            CREATED_AT,
            List.of(TARGET, TARGET.plusDays(1), TARGET.plusDays(2)));
    jdbc.update("UPDATE job_post SET headcount = 2 WHERE id = ?", id);
    int accepted = 2;
    for (LocalDate date : List.of(TARGET, TARGET.plusDays(1), TARGET.plusDays(2))) {
      jdbc.update(
          "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ? AND work_date = ?",
          accepted--,
          id,
          date);
    }

    adminStatsService.aggregate(TARGET);

    assertThat(adminStatsService.getStats(new StatsRequest(TARGET, TARGET, "47")))
        .singleElement()
        .satisfies(row -> {
          assertThat(row.headcountSum()).isEqualTo(6);
          assertThat(row.acceptedCount()).isEqualTo(3);
          assertThat(row.matchRate()).isEqualTo(50.0);
        });
  }

  private AdminStatsService spiedAdminStatsService() {
    return AopTestUtils.getUltimateTargetObject(adminStatsService);
  }

  private long job(String status, LocalDate workDate, int headcount, int acceptedCount) {
    long id = JobFixture.insert(jdbc, poster, status, CREATED_AT, List.of(workDate));
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, id);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ?", acceptedCount, id);
    return id;
  }

  private long worker() {
    workerSeq++;
    return MemberFixture.insert(
        jdbc, passwordEncoder, "stb-worker" + workerSeq + "@farm.com", "USER", "ACTIVE");
  }

  private void settlement(long job, int dailyWage, int workDays, LocalDateTime createdAt) {
    long worker = worker();
    long application = ApplicationFixture.insert(jdbc, job, worker, "COMPLETED");
    long id =
        SettlementFixture.insert(jdbc, application, poster, worker, dailyWage, workDays, "UNPAID");
    jdbc.update("UPDATE settlement SET created_at = ? WHERE id = ?", createdAt, id);
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private List<Map<String, Object>> stats(LocalDate statDate, String regionCode) {
    return jdbc.queryForList(
        "SELECT posted_count, headcount_sum, accepted_count, application_count, settlement_amount"
            + " FROM daily_stat WHERE stat_date = ? AND region_code = ?",
        statDate,
        regionCode);
  }

  private List<Map<String, Object>> allStats() {
    return jdbc.queryForList(
        "SELECT stat_date, region_code, posted_count, headcount_sum, accepted_count,"
            + " application_count, settlement_amount FROM daily_stat"
            + " ORDER BY stat_date, region_code");
  }

  private long statRowCount(LocalDate statDate) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM daily_stat WHERE stat_date = ?", Long.class, statDate);
  }

  private long regionCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM common_code WHERE group_code = 'REGION'", Long.class);
  }

  private Map<String, Object> statsStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'STATS'",
        executionId);
  }
}
