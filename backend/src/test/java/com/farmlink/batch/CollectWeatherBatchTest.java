package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.weather.domain.ForecastCollection;
import com.farmlink.weather.domain.ForecastException;
import com.farmlink.weather.domain.ForecastRow;
import com.farmlink.weather.domain.WeatherForecastRow;
import com.farmlink.weather.service.FakeForecastClient;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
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
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.annotation.Transactional;

class CollectWeatherBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-07-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 7, 1);
  private static final LocalDate TARGET = LocalDate.of(2031, 6, 30);
  private static final LocalDateTime POSTED_AT = LocalDateTime.of(2031, 6, 1, 9, 0);
  private static final double LAT_A = 37.5703777777777;
  private static final double LON_A = 126.981641666666;
  private static final double LAT_B = 35.1032166666666;
  private static final double LON_B = 129.034508333333;

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  private long poster;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    poster = MemberFixture.insert(jdbc, passwordEncoder, "cwb-poster@farm.com", "USER", "ACTIVE");
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(weatherMapper, spiedFakeForecastClient());
    spiedFakeForecastClient().clearFailures();
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM weather_forecast");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'cwb-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] 클라이언트가 항상 ForecastException이어도 Job과 COLLECT_WEATHER는 COMPLETED이고 writeCount가 readCount보다 작으며 다른 Step 결과는 정상일 때와 같다")
  void clientFailureDoesNotFailJobAndOtherStepsAreSameAsSuccess() {
    long job = job("OPEN", LAT_A, LON_A, TODAY.plusDays(1));
    long worker =
        MemberFixture.insert(jdbc, passwordEncoder, "cwb-worker@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    jdbc.update("UPDATE member SET phone = NULL WHERE id IN (?, ?)", poster, worker);
    doThrow(new ForecastException("항상 실패"))
        .when(spiedFakeForecastClient())
        .fetch(anyInt(), anyInt(), any(LocalDateTime.class));

    JobExecution failing = runAndWait(TARGET);

    assertThat(failing.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    Map<String, Object> failingCollect = step(failing.getId(), "COLLECT_WEATHER");
    assertThat(failingCollect)
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 0L);
    assertThat((Long) failingCollect.get("WRITE_COUNT"))
        .isLessThan((Long) failingCollect.get("READ_COUNT"));
    List<Map<String, Object>> failingOtherSteps = otherSteps(failing.getId());

    Mockito.reset(spiedFakeForecastClient());
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM weather_forecast");
    BatchFixture.deleteExecutionsAndStats(jdbc);

    JobExecution normal = runAndWait(TARGET);

    assertThat(normal.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(normal.getId(), "COLLECT_WEATHER"))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
    assertThat(otherSteps(normal.getId())).isEqualTo(failingOtherSteps);
  }

  @Test
  @DisplayName(
      "[BAT-01] 뒤 격자의 저장이 DB 오류를 던지면 COLLECT_WEATHER가 FAILED이고 앞 격자 예보는 남으며 정상으로 돌려 다시 실행하면 앞 격자를 부르지 않고 COMPLETED다")
  void saveErrorFailsStepButKeepsEarlierGridAndRerunSkipsIt() {
    job("OPEN", LAT_A, LON_A, TODAY);
    job("OPEN", LAT_B, LON_B, TODAY);
    doThrow(new DataAccessResourceFailureException("저장 실패"))
        .when(weatherMapper)
        .upsertAll(
            argThat((List<WeatherForecastRow> rows) ->
                rows.getFirst().nx() == 97 && rows.getFirst().ny() == 74));

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(step(failed.getId(), "COLLECT_WEATHER")).containsEntry("STATUS", "FAILED");
    assertThat(rowCount(60, 127)).isPositive();
    assertThat(rowCount(97, 74)).isZero();

    Mockito.reset(weatherMapper);
    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(step(restarted.getId(), "COLLECT_WEATHER")).containsEntry("STATUS", "COMPLETED");
    assertThat(rowCount(60, 127)).isPositive();
    assertThat(rowCount(97, 74)).isPositive();
    verify(spiedFakeForecastClient(), times(1)).fetch(eq(60), eq(127), any(LocalDateTime.class));
    verify(spiedFakeForecastClient(), times(2)).fetch(eq(97), eq(74), any(LocalDateTime.class));
  }

  @Test
  @DisplayName(
      "[BAT-01] COLLECT_WEATHER가 DB 오류로 FAILED면 ALERT_WEATHER는 돌지 않고 REENCRYPT_PHONE부터는 돈다. 재시작하면 COLLECT_WEATHER와 ALERT_WEATHER만 돌고 다시 받은 예보로 WEATHER_ALERT 알림이 생긴다")
  void collectFailureSkipsAlertAndRestartRunsAlertWithFreshForecast() {
    long jobId = job("OPEN", LAT_A, LON_A, TODAY);
    long worker =
        MemberFixture.insert(jdbc, passwordEncoder, "cwb-worker@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, jobId, worker, "ACCEPTED");
    jdbc.update("UPDATE member SET phone = NULL WHERE id IN (?, ?)", poster, worker);
    doAnswer(invocation -> alertRows(invocation.getArgument(2)))
        .when(spiedFakeForecastClient())
        .fetch(anyInt(), anyInt(), any(LocalDateTime.class));
    doThrow(new DataAccessResourceFailureException("저장 실패")).when(weatherMapper).upsertAll(any());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .contains("COLLECT_WEATHER")
        .doesNotContain("ALERT_WEATHER")
        .contains("REENCRYPT_PHONE", "REENCRYPT_HISTORY_PHONE", "PURGE_WITHDRAWN");
    assertThat(weatherAlertCount()).isZero();

    Mockito.reset(weatherMapper);
    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId()))
        .containsExactly("COLLECT_WEATHER", "ALERT_WEATHER");
    List<Map<String, Object>> alerts =
        jdbc.queryForList(
            "SELECT member_id, message FROM notification WHERE type = 'WEATHER_ALERT'");
    assertThat(alerts)
        .hasSize(2)
        .allSatisfy(row -> assertThat((String) row.get("message")).contains("강풍"));
    assertThat(alerts)
        .extracting(row -> ((Number) row.get("member_id")).longValue())
        .containsExactlyInAnyOrder(poster, worker);
  }

  @Test
  @DisplayName(
      "[BAT-01] 일 배치 Job이 끝나면 Step 목록에 COLLECT_WEATHER가 REMIND_WORK 뒤에, ALERT_WEATHER가 COLLECT_WEATHER 뒤에 있다")
  void collectWeatherStepFollowsRemindWork() {
    job("OPEN", LAT_A, LON_A, TODAY);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .endsWith(
            "REMIND_WORK",
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
    assertThat(dailyBatchTasks.collectWeather()).isEqualTo(new ForecastCollection(1, 1));
  }

  @Test
  @DisplayName(
      "[WTH-02] 일 배치 Job이 끝나면 ALERT_WEATHER가 COLLECT_WEATHER 뒤에 있고 수집이 모두 실패해 예보가 없어도 COMPLETED이며 건수가 0이다")
  void alertWeatherStepRunsAfterCollectEvenWhenCollectionFails() {
    long jobId = job("OPEN", LAT_A, LON_A, TODAY);
    long worker =
        MemberFixture.insert(jdbc, passwordEncoder, "cwb-worker@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, jobId, worker, "ACCEPTED");
    doThrow(new ForecastException("항상 실패"))
        .when(spiedFakeForecastClient())
        .fetch(anyInt(), anyInt(), any(LocalDateTime.class));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .endsWith(
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
    assertThat(step(execution.getId(), "ALERT_WEATHER"))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
  }

  @Test
  @Transactional
  @DisplayName("[BAT-01] ALERT_WEATHER는 targetDate가 아니라 실행일 기준 오늘 예보로 경보를 만든다")
  void alertWeatherUsesExecutionDayNotTargetDate() {
    long jobId = job("OPEN", LAT_A, LON_A, TODAY);
    long worker =
        MemberFixture.insert(jdbc, passwordEncoder, "cwb-worker@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, jobId, worker, "ACCEPTED");
    weatherMapper.upsertAll(
        List.of(
            new WeatherForecastRow(
                60,
                127,
                TODAY.atTime(9, 0),
                TODAY.atTime(2, 0),
                20,
                10,
                0,
                1,
                new BigDecimal("9.0"),
                null,
                null,
                TODAY.atTime(2, 11))));

    long created = dailyBatchTasks.alertWeather(TARGET);

    assertThat(created).isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WEATHER_ALERT'", Integer.class))
        .isEqualTo(2);
  }

  private List<ForecastRow> alertRows(LocalDateTime baseAt) {
    List<ForecastRow> rows = new ArrayList<>();
    for (int hour = 1; hour <= 72; hour++) {
      LocalDateTime fcstAt = baseAt.plusHours(hour);
      rows.add(new ForecastRow("TMP", fcstAt, "20"));
      rows.add(new ForecastRow("POP", fcstAt, "10"));
      rows.add(new ForecastRow("PTY", fcstAt, "0"));
      rows.add(new ForecastRow("SKY", fcstAt, "1"));
      rows.add(new ForecastRow("WSD", fcstAt, "9.0"));
      rows.add(new ForecastRow("PCP", fcstAt, "강수없음"));
      rows.add(new ForecastRow("SNO", fcstAt, "적설없음"));
    }
    return rows;
  }

  private int weatherAlertCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE type = 'WEATHER_ALERT'", Integer.class);
  }

  private long job(String status, double latitude, double longitude, LocalDate workDate) {
    long id = JobFixture.insert(jdbc, poster, status, POSTED_AT, List.of(workDate));
    jdbc.update(
        "UPDATE job_post SET latitude = ?, longitude = ? WHERE id = ?",
        BigDecimal.valueOf(latitude),
        BigDecimal.valueOf(longitude),
        id);
    return id;
  }

  private Map<String, Object> step(long executionId, String name) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = ?",
        executionId,
        name);
  }

  private List<Map<String, Object>> otherSteps(long executionId) {
    return jdbc
        .queryForList(
            "SELECT STEP_NAME, STATUS, READ_COUNT, WRITE_COUNT FROM BATCH_STEP_EXECUTION"
                + " WHERE JOB_EXECUTION_ID = ? ORDER BY STEP_EXECUTION_ID",
            executionId)
        .stream()
        .filter(row -> !"COLLECT_WEATHER".equals(row.get("STEP_NAME")))
        .toList();
  }

  private long rowCount(int nx, int ny) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM weather_forecast WHERE nx = ? AND ny = ?", Long.class, nx, ny);
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return jobRepository.getJobExecution(item.id());
  }

  private FakeForecastClient spiedFakeForecastClient() {
    return AopTestUtils.getUltimateTargetObject(fakeForecastClient);
  }
}
