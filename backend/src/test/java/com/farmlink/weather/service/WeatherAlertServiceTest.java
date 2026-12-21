package com.farmlink.weather.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.weather.domain.WeatherForecastRow;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class WeatherAlertServiceTest extends SpyBeansIntegrationTestBase {

  private static final Instant FIXED = Instant.parse("2031-03-31T23:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime POSTED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime BASE_AT = LocalDateTime.of(2031, 4, 1, 2, 0);
  private static final double LAT_A = 37.5703777777777;
  private static final double LON_A = 126.981641666666;
  private static final double LAT_B = 35.1032166666666;
  private static final double LON_B = 129.034508333333;

  @Autowired WeatherService weatherService;
  @Autowired JdbcTemplate jdbc;

  private long poster;

  @BeforeEach
  void setUp() {
    doReturn(FIXED).when(clock).instant();
    poster = member("was-poster@farm.com");
  }

  @Test
  @DisplayName("[WTH-02] 이유 둘(비·눈, 강풍)이 있으면 알림 문구에 공고 제목, 작업일과 비·눈, 강풍이 들어간다")
  void alertMessageHasTitleDateAndReasons() {
    long job = job(poster, "OPEN", LAT_A, LON_A, TODAY);
    forecast(60, 127, TODAY.atTime(9, 0), 20, 60, 1, "9.0");

    int created = weatherService.alert(TODAY);

    assertThat(created).isEqualTo(1);
    Map<String, Object> notification =
        jdbc.queryForMap(
            "SELECT type, message, job_post_id, application_id FROM notification"
                + " WHERE member_id = ?",
            poster);
    assertThat(notification)
        .containsEntry("type", "WEATHER_ALERT")
        .containsEntry("message", "\"사과 수확 일손\" 4/1 작업일에 비·눈, 강풍 예보가 있어요. 공고에서 예보를 확인하세요.")
        .containsEntry("job_post_id", job)
        .containsEntry("application_id", null);
  }

  @Test
  @DisplayName("[WTH-02] 구인자와 그 작업일을 고른 ACCEPTED 작업자 둘만 받고 다른 날짜만 고른 작업자와 APPLIED 작업자는 받지 않는다")
  void alertTargetsPosterAndAcceptedWorkersOfTheWorkDate() {
    long job = job(poster, "OPEN", LAT_A, LON_A, TODAY, TODAY.plusDays(1));
    long worker1 = member("was-worker1@farm.com");
    long worker2 = member("was-worker2@farm.com");
    long otherDateWorker = member("was-other-date@farm.com");
    long appliedWorker = member("was-applied@farm.com");
    long app1 = ApplicationFixture.insert(jdbc, job, worker1, "ACCEPTED", List.of(TODAY));
    long app2 = ApplicationFixture.insert(jdbc, job, worker2, "ACCEPTED", List.of(TODAY));
    ApplicationFixture.insert(jdbc, job, otherDateWorker, "ACCEPTED", List.of(TODAY.plusDays(1)));
    ApplicationFixture.insert(jdbc, job, appliedWorker, "APPLIED", List.of(TODAY));
    forecast(60, 127, TODAY.atTime(9, 0), 20, 10, 0, "9.0");

    int created = weatherService.alert(TODAY);

    assertThat(created).isEqualTo(3);
    List<Map<String, Object>> notifications =
        jdbc.queryForList(
            "SELECT member_id, application_id FROM notification WHERE type = 'WEATHER_ALERT'");
    assertThat(notifications)
        .hasSize(3)
        .anySatisfy(row ->
            assertThat(row)
                .containsEntry("member_id", poster)
                .containsEntry("application_id", null))
        .anySatisfy(row ->
            assertThat(row)
                .containsEntry("member_id", worker1)
                .containsEntry("application_id", app1))
        .anySatisfy(row ->
            assertThat(row)
                .containsEntry("member_id", worker2)
                .containsEntry("application_id", app2));
  }

  @Test
  @DisplayName("[WTH-02] 같은 날 alert를 두 번 하면 알림이 늘지 않고 사이에 새로 수락된 작업자만 받으며 이유가 바뀌어도 기존 회원은 새 알림이 없다")
  void secondAlertNotifiesOnlyNewlyAcceptedWorker() {
    long job = job(poster, "OPEN", LAT_A, LON_A, TODAY);
    long worker1 = member("was-worker1@farm.com");
    ApplicationFixture.insert(jdbc, job, worker1, "ACCEPTED", List.of(TODAY));
    forecast(60, 127, TODAY.atTime(9, 0), 20, 10, 0, "9.0");
    assertThat(weatherService.alert(TODAY)).isEqualTo(2);

    long worker2 = member("was-worker2@farm.com");
    long app2 = ApplicationFixture.insert(jdbc, job, worker2, "ACCEPTED", List.of(TODAY));
    forecast(60, 127, TODAY.atTime(9, 0), 35, 10, 0, "2.0");
    clearInvocations(notificationService);

    int second = weatherService.alert(TODAY);

    assertThat(second).isEqualTo(1);
    ArgumentCaptor<List<NotificationDraft>> captor = ArgumentCaptor.forClass(List.class);
    verify(notificationService, times(1))
        .notifyEach(eq(NotificationType.WEATHER_ALERT), captor.capture());
    assertThat(captor.getValue())
        .singleElement()
        .satisfies(draft -> {
          assertThat(draft.memberId()).isEqualTo(worker2);
          assertThat(draft.jobPostId()).isEqualTo(job);
          assertThat(draft.applicationId()).isEqualTo(app2);
          assertThat(draft.jobTitle()).isEqualTo("사과 수확 일손");
          assertThat(draft.params()).containsEntry("workDate", "4/1");
          assertThat(draft.params().get("reason")).contains("폭염");
          assertThat(draft.dedupeKey())
              .isEqualTo("WEATHER_ALERT:" + job + ":" + TODAY + ":" + worker2);
        });
    assertThat(notificationCount(poster)).isEqualTo(1);
    assertThat(notificationCount(worker1)).isEqualTo(1);
    assertThat(notificationCount(worker2)).isEqualTo(1);
    assertThat(messageOf(worker1)).contains("강풍").doesNotContain("폭염");
    assertThat(messageOf(worker2)).contains("폭염").doesNotContain("강풍");
    assertThat(
            jdbc.queryForList(
                "SELECT n.member_id FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.type = 'WEATHER_ALERT'",
                Long.class))
        .containsExactlyInAnyOrder(poster, worker1, worker2);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox o"
                    + " JOIN notification n ON n.id = o.notification_id"
                    + " WHERE n.member_id = ?",
                Integer.class,
                worker2))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[WTH-02] 예보가 없는 작업일, 좌표가 없는 공고, CANCELED·HIDDEN·COMPLETED 공고, 작업일이 오늘 이전·글피 이후면 알림이 없다")
  void skipsIneligibleJobs() {
    long worker = member("was-worker@farm.com");
    long noForecast = job(poster, "OPEN", LAT_B, LON_B, TODAY);
    long noCoords = job(poster, "OPEN", null, null, TODAY);
    long canceled = job(poster, "CANCELED", LAT_A, LON_A, TODAY);
    long hidden = job(poster, "HIDDEN", LAT_A, LON_A, TODAY);
    long completed = job(poster, "COMPLETED", LAT_A, LON_A, TODAY);
    long past = job(poster, "OPEN", LAT_A, LON_A, TODAY.minusDays(1));
    long future = job(poster, "OPEN", LAT_A, LON_A, TODAY.plusDays(3));
    for (long job : List.of(noForecast, noCoords, canceled, hidden, completed, past, future)) {
      ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED");
    }
    forecast(60, 127, TODAY.atTime(9, 0), 20, 10, 0, "9.0");
    forecast(60, 127, TODAY.minusDays(1).atTime(9, 0), 20, 10, 0, "9.0");
    forecast(60, 127, TODAY.plusDays(3).atTime(9, 0), 20, 10, 0, "9.0");

    int created = weatherService.alert(TODAY);

    assertThat(created).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'WEATHER_ALERT'", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("[WTH-02] 이미 경보를 받은 회원은 alert를 다시 실행해도 notifyEach를 부르지 않는다")
  void alreadyAlertedMemberIsExcludedBeforeNotifyEach() {
    long job = job(poster, "OPEN", LAT_A, LON_A, TODAY);
    forecast(60, 127, TODAY.atTime(9, 0), 20, 10, 0, "9.0");
    assertThat(weatherService.alert(TODAY)).isEqualTo(1);
    clearInvocations(notificationService);

    int second = weatherService.alert(TODAY);

    assertThat(second).isZero();
    verify(notificationService, never()).notifyEach(any(), any());
    assertThat(notificationCount(poster)).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-04] 경보 알림을 만든 직후 알림마다 outbox가 PENDING이고 send_after는 실행일 09:00이다")
  void alertCreatesPendingOutboxWithBatchSendTime() {
    long job = job(poster, "OPEN", LAT_A, LON_A, TODAY);
    long worker = member("was-worker@farm.com");
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED", List.of(TODAY));
    forecast(60, 127, TODAY.atTime(9, 0), 20, 10, 0, "9.0");

    assertThat(weatherService.alert(TODAY)).isEqualTo(2);

    List<Map<String, Object>> outbox =
        jdbc.queryForList("SELECT status, send_after FROM notification_outbox ORDER BY id");
    assertThat(outbox)
        .hasSize(2)
        .allSatisfy(row ->
            assertThat(row)
                .containsEntry("status", "PENDING")
                .containsEntry(
                    "send_after", LocalDateTime.of(TODAY, java.time.LocalTime.of(9, 0))));
  }

  @Test
  @DisplayName("[WTH-02] 같은 격자의 공고가 여럿이어도 경보는 예보를 격자마다 한 번만 읽는다")
  void readsForecastOncePerGrid() {
    long otherPoster = member("was-poster2@farm.com");
    job(poster, "OPEN", LAT_A, LON_A, TODAY);
    job(otherPoster, "OPEN", LAT_A + 0.001, LON_A, TODAY);
    forecast(60, 127, TODAY.atTime(9, 0), 20, 10, 0, "9.0");
    clearInvocations(weatherMapper);

    int created = weatherService.alert(TODAY);

    assertThat(created).isEqualTo(2);
    verify(weatherMapper, times(1)).findForecast(eq(60), eq(127), any(), any());
  }

  @Test
  @DisplayName(
      "[WTH-02] CLOSED 공고의 모레 작업일을 고른 ACCEPTED 작업자와 구인자가 경보를 받고 알림 키가 공고 id·작업일·회원 id 형식이다")
  void closedJobOnDayAfterTomorrowAlertsPosterAndWorkerWithKeys() {
    LocalDate workDate = TODAY.plusDays(2);
    long job = job(poster, "CLOSED", LAT_A, LON_A, workDate);
    long worker = member("was-closed-worker@farm.com");
    ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED", List.of(workDate));
    forecast(60, 127, workDate.atTime(9, 0), 20, 10, 0, "9.0");

    int created = weatherService.alert(TODAY);

    assertThat(created).isEqualTo(2);
    List<Map<String, Object>> notifications =
        jdbc.queryForList(
            "SELECT member_id, dedupe_key FROM notification"
                + " WHERE type = 'WEATHER_ALERT' AND job_post_id = ?",
            job);
    assertThat(notifications)
        .containsExactlyInAnyOrder(
            Map.of(
                "member_id",
                poster,
                "dedupe_key",
                "WEATHER_ALERT:" + job + ":" + workDate + ":" + poster),
            Map.of(
                "member_id",
                worker,
                "dedupe_key",
                "WEATHER_ALERT:" + job + ":" + workDate + ":" + worker));
  }

  private long member(String email) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE");
  }

  private long job(
      long posterId, String status, Double latitude, Double longitude, LocalDate... workDates) {
    long id = JobFixture.insert(jdbc, posterId, status, POSTED_AT, List.of(workDates));
    if (latitude != null) {
      jdbc.update(
          "UPDATE job_post SET latitude = ?, longitude = ? WHERE id = ?",
          BigDecimal.valueOf(latitude),
          BigDecimal.valueOf(longitude),
          id);
    }
    return id;
  }

  private void forecast(
      int nx, int ny, LocalDateTime fcstAt, Integer tmp, Integer pop, Integer pty, String wsd) {
    weatherMapper.upsertAll(
        List.of(
            new WeatherForecastRow(
                nx,
                ny,
                fcstAt,
                BASE_AT,
                tmp,
                pop,
                pty,
                1,
                new BigDecimal(wsd),
                null,
                null,
                BASE_AT.plusMinutes(11))));
  }

  private int notificationCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE type = 'WEATHER_ALERT' AND member_id = ?",
        Integer.class,
        memberId);
  }

  private String messageOf(long memberId) {
    return jdbc.queryForObject(
        "SELECT message FROM notification WHERE type = 'WEATHER_ALERT' AND member_id = ?",
        String.class,
        memberId);
  }
}
