package com.farmlink.weather.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.weather.WeatherProperties;
import com.farmlink.weather.domain.ForecastCollection;
import com.farmlink.weather.domain.ForecastRow;
import com.farmlink.weather.domain.Grid;
import com.farmlink.weather.domain.GridConverter;
import com.farmlink.weather.domain.WeatherForecastRow;
import com.farmlink.weather.mapper.WeatherMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(OutputCaptureExtension.class)
class WeatherServiceTest extends IntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T00:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime BASE_AT = LocalDateTime.of(2031, 4, 1, 8, 0);
  private static final LocalDateTime POSTED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final String POSTER_EMAIL = "wth-service-poster@farm.com";
  private static final String SERVICE_KEY = "secret-service-key";

  private static final double LAT_A = 37.5703777777777;
  private static final double LON_A = 126.981641666666;
  private static final double LAT_B = 35.1032166666666;
  private static final double LON_B = 129.034508333333;
  private static final double LAT_C = 33.4963111111111;
  private static final double LON_C = 126.533208333333;

  @Autowired WeatherMapper mapper;
  @Autowired NotificationService notificationService;
  @Autowired JdbcTemplate jdbc;

  private long poster;
  private CountingForecastClient client;

  @BeforeEach
  void setUp() {
    jdbc.update(
        "INSERT INTO member (email, password, name, phone, member_type, status, grade_code,"
            + " created_at, updated_at) VALUES (?, 'x', '구인자', '010-0000-0000', 'USER', 'ACTIVE',"
            + " 'SPROUT', ?, ?)",
        POSTER_EMAIL,
        POSTED_AT,
        POSTED_AT);
    poster = jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, POSTER_EMAIL);
    client = new CountingForecastClient();
  }

  @AfterEach
  void tearDown() {
    client.clearFailures();
    jdbc.update("DELETE FROM weather_forecast");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post WHERE poster_id = ?", poster);
    jdbc.update("DELETE FROM member WHERE email = ?", POSTER_EMAIL);
  }

  @Test
  @DisplayName("[WTH-01] 같은 격자의 공고 셋과 다른 격자의 공고 하나가 있으면 collect는 격자 두 번만 호출하고 반환값이 2다")
  void collectsEachGridOnce() {
    job("OPEN", LAT_A, LON_A, TODAY);
    job("OPEN", LAT_A + 0.001, LON_A, TODAY);
    job("CLOSED", LAT_A, LON_A + 0.001, TODAY);
    job("OPEN", LAT_B, LON_B, TODAY);

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls).containsExactlyInAnyOrder(new Grid(60, 127), new Grid(97, 74));
    assertThat(result).isEqualTo(new ForecastCollection(2, 2));
  }

  @Test
  @DisplayName(
      "[WTH-01] 좌표 없는 공고, CANCELED·HIDDEN·COMPLETED 공고, 작업일이 어제 이전이거나 글피 이후뿐인 공고는 collect 대상이 아니다")
  void skipsIneligibleJobs() {
    job("OPEN", null, null, TODAY);
    job("CANCELED", LAT_A, LON_A, TODAY);
    job("HIDDEN", LAT_B, LON_B, TODAY);
    job("COMPLETED", LAT_C, LON_C, TODAY);
    job("OPEN", LAT_A, LON_A, TODAY.minusDays(1));
    job("OPEN", LAT_B, LON_B, TODAY.plusDays(3));

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls).isEmpty();
    assertThat(result).isEqualTo(new ForecastCollection(0, 0));
  }

  @Test
  @DisplayName("[WTH-01] OPEN·CLOSED 공고이고 작업일이 오늘·내일·모레인 공고는 collect 대상이다")
  void collectsOpenAndClosedJobsWithinWindow() {
    List<double[]> coords =
        List.of(
            new double[] {LAT_A, LON_A},
            new double[] {37.5, 127.5},
            new double[] {36.0, 127.5},
            new double[] {LAT_B, LON_B},
            new double[] {35.0, 127.0},
            new double[] {LAT_C, LON_C});
    List<Grid> expected = new ArrayList<>();
    LocalDate[] dates = {TODAY, TODAY.plusDays(1), TODAY.plusDays(2)};
    for (int i = 0; i < coords.size(); i++) {
      String status = i < 3 ? "OPEN" : "CLOSED";
      LocalDate workDate = dates[i % 3];
      job(status, coords.get(i)[0], coords.get(i)[1], workDate);
      expected.add(GridConverter.toGrid(coords.get(i)[0], coords.get(i)[1]));
    }

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls).containsExactlyInAnyOrderElementsOf(expected);
    assertThat(result).isEqualTo(new ForecastCollection(6, 6));
  }

  @Test
  @DisplayName("[WTH-01] 격자에 이번 발표와 같은 발표가 저장돼 있으면 그 격자는 호출하지 않고 성공 수에 센다")
  void skipsFetchWhenLatestAnnouncementStored() {
    job("OPEN", LAT_A, LON_A, TODAY);
    saveRow(60, 127, TODAY.atTime(9, 0), BASE_AT);

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls).isEmpty();
    assertThat(result).isEqualTo(new ForecastCollection(1, 1));
  }

  @Test
  @DisplayName("[WTH-01] 격자에 이전 발표만 저장돼 있으면 호출하고 이번 발표로 덮는다")
  void fetchesWhenOnlyOlderAnnouncementStored() {
    job("OPEN", LAT_A, LON_A, TODAY);
    saveRow(60, 127, TODAY.atTime(9, 0), BASE_AT.minusHours(3));

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls).containsExactly(new Grid(60, 127));
    assertThat(result).isEqualTo(new ForecastCollection(1, 1));
    assertThat(mapper.findLatestBaseAt(60, 127)).isEqualTo(BASE_AT);
  }

  @Test
  @DisplayName("[WTH-01] 같은 날짜로 collect를 두 번 해도 두 번째는 호출이 없고 행이 늘지 않는다")
  void secondCollectSameDayDoesNotFetchOrAddRows() {
    job("OPEN", LAT_A, LON_A, TODAY);
    WeatherService service = service(SERVICE_KEY, 1000);
    service.collect(TODAY);
    long rowsAfterFirst = rowCount(60, 127);

    ForecastCollection second = service.collect(TODAY);

    assertThat(rowsAfterFirst).isPositive();
    assertThat(client.calls).containsExactly(new Grid(60, 127));
    assertThat(second).isEqualTo(new ForecastCollection(1, 1));
    assertThat(rowCount(60, 127)).isEqualTo(rowsAfterFirst);
  }

  @Test
  @DisplayName(
      "[WTH-01] 격자 하나의 호출이 ForecastException이면 그 격자만 건너뛰고 다른 격자는 저장하며 로그에 격자와 원인은 있고 서비스 키는 없다")
  void skipsFailedGridAndLogsWithoutKey(CapturedOutput output) {
    job("OPEN", LAT_A, LON_A, TODAY);
    job("OPEN", LAT_B, LON_B, TODAY);
    client.failFor(60, 127);

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(result).isEqualTo(new ForecastCollection(2, 1));
    assertThat(rowCount(60, 127)).isZero();
    assertThat(rowCount(97, 74)).isPositive();
    assertThat(output.getOut())
        .contains("nx=60", "ny=127", "FakeFailure")
        .doesNotContain(SERVICE_KEY);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   "})
  @DisplayName("[WTH-01] 서비스 키가 비어 있으면 호출과 삭제 없이 0건을 돌려주고 예외가 없다")
  void blankServiceKeySkipsCollectionAndDeletion(String key) {
    job("OPEN", LAT_A, LON_A, TODAY);
    saveRow(60, 127, TODAY.minusDays(1).atTime(23, 0), BASE_AT);

    ForecastCollection result = service(key, 1000).collect(TODAY);

    assertThat(client.calls).isEmpty();
    assertThat(result).isEqualTo(new ForecastCollection(0, 0));
    assertThat(rowCount(60, 127)).isEqualTo(1);
  }

  @Test
  @DisplayName("[WTH-01] 격자 상한이 2이고 작업일이 다른 대상 격자가 3이면 가장 이른 작업일의 두 격자만 호출한다")
  void limitsGridsByEarliestWorkDate() {
    job("OPEN", LAT_A, LON_A, TODAY.plusDays(2));
    job("OPEN", LAT_B, LON_B, TODAY.plusDays(2));
    job("OPEN", LAT_B + 0.001, LON_B, TODAY);
    job("OPEN", LAT_C, LON_C, TODAY.plusDays(1));

    ForecastCollection result = service(SERVICE_KEY, 2).collect(TODAY);

    assertThat(client.calls).containsExactly(new Grid(97, 74), new Grid(53, 38));
    assertThat(result).isEqualTo(new ForecastCollection(2, 2));
  }

  @Test
  @DisplayName("[WTH-01] collect는 fcst_at이 어제 23시인 행은 지우고 오늘 0시인 행은 남긴다")
  void deletesForecastsBeforeTodayMidnight() {
    saveRow(60, 127, TODAY.minusDays(1).atTime(23, 0), BASE_AT);
    saveRow(60, 127, TODAY.atStartOfDay(), BASE_AT);

    service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(countAt(TODAY.minusDays(1).atTime(23, 0))).isZero();
    assertThat(countAt(TODAY.atStartOfDay())).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[WTH-01] 서로 다른 격자 7개가 모두 실패하면 연속 5번 실패에서 멈춰 호출은 5번이고 결과는 (7, 0), 어제 예보 행은 지워지며 WARN이 한 번이다")
  void stopsFetchingAfterFiveConsecutiveFailures(CapturedOutput output) {
    List<Grid> ordered = sevenJobsSorted();
    for (Grid grid : ordered) {
      client.failFor(grid.nx(), grid.ny());
    }
    saveRow(1, 1, TODAY.minusDays(1).atTime(23, 0), BASE_AT);

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls).containsExactlyElementsOf(ordered.subList(0, 5));
    assertThat(result).isEqualTo(new ForecastCollection(7, 0));
    assertThat(countAt(TODAY.minusDays(1).atTime(23, 0))).isZero();
    assertThat(occurrences(output.getOut(), "남은 격자를 부르지 않습니다")).isEqualTo(1);
    assertThat(output.getOut()).doesNotContain(SERVICE_KEY);
  }

  @Test
  @DisplayName("[WTH-01] 4번 연속 실패 뒤 성공하고 다시 2번 실패하면 7개 격자를 모두 호출하고 결과는 (7, 1)이다")
  void resetsConsecutiveFailuresAfterSuccess() {
    List<Grid> ordered = sevenJobsSorted();
    for (int index = 0; index < 4; index++) {
      client.failFor(ordered.get(index).nx(), ordered.get(index).ny());
    }
    for (int index = 5; index < 7; index++) {
      client.failFor(ordered.get(index).nx(), ordered.get(index).ny());
    }

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls).containsExactlyElementsOf(ordered);
    assertThat(result).isEqualTo(new ForecastCollection(7, 1));
  }

  @Test
  @DisplayName("[WTH-01] 5번 실패로 멈춘 뒤 남은 격자에 이번 발표가 저장돼 있으면 호출 없이 성공 수에 센다")
  void countsStoredGridWithoutCallingAfterStopped() {
    List<Grid> ordered = sevenJobsSorted();
    for (Grid grid : ordered.subList(0, 5)) {
      client.failFor(grid.nx(), grid.ny());
    }
    Grid stored = ordered.get(5);
    saveRow(stored.nx(), stored.ny(), TODAY.atTime(9, 0), BASE_AT);

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls).containsExactlyElementsOf(ordered.subList(0, 5));
    assertThat(result).isEqualTo(new ForecastCollection(7, 1));
  }

  @Test
  @DisplayName("[WTH-01] 실패 3번 뒤 이번 발표가 저장된 격자를 지나 다시 실패 2번이면 거기서 멈춰 남은 격자를 부르지 않는다")
  void stopsAfterStoredGridBetweenFailures() {
    List<Grid> ordered = sevenJobsSorted();
    for (int index : new int[] {0, 1, 2, 4, 5}) {
      client.failFor(ordered.get(index).nx(), ordered.get(index).ny());
    }
    Grid stored = ordered.get(3);
    saveRow(stored.nx(), stored.ny(), TODAY.atTime(9, 0), BASE_AT);

    ForecastCollection result = service(SERVICE_KEY, 1000).collect(TODAY);

    assertThat(client.calls)
        .containsExactlyElementsOf(
            List.of(
                ordered.get(0), ordered.get(1), ordered.get(2), ordered.get(4), ordered.get(5)));
    assertThat(result).isEqualTo(new ForecastCollection(7, 1));
  }

  private List<Grid> sevenJobsSorted() {
    double[][] coords = {
      {37.5, 127.0},
      {37.6, 127.1},
      {35.1, 129.0},
      {36.0, 128.0},
      {34.0, 127.5},
      {37.0, 126.5},
      {38.0, 127.5},
    };
    List<Grid> grids = new ArrayList<>();
    for (double[] coord : coords) {
      job("OPEN", coord[0], coord[1], TODAY);
      grids.add(GridConverter.toGrid(coord[0], coord[1]));
    }
    grids.sort(Comparator.comparingInt(Grid::nx).thenComparingInt(Grid::ny));
    return grids;
  }

  private static int occurrences(String text, String word) {
    return text.split(word, -1).length - 1;
  }

  private WeatherService service(String key, int maxGrids) {
    return new WeatherService(
        mapper,
        client,
        new WeatherProperties("http://localhost", key, 3000, 5000, maxGrids),
        notificationService,
        FIXED);
  }

  private long job(String status, Double latitude, Double longitude, LocalDate workDate) {
    long id = JobFixture.insert(jdbc, poster, status, POSTED_AT, List.of(workDate));
    if (latitude != null) {
      jdbc.update(
          "UPDATE job_post SET latitude = ?, longitude = ? WHERE id = ?",
          BigDecimal.valueOf(latitude),
          BigDecimal.valueOf(longitude),
          id);
    }
    return id;
  }

  private void saveRow(int nx, int ny, LocalDateTime fcstAt, LocalDateTime baseAt) {
    mapper.upsertAll(
        List.of(
            new WeatherForecastRow(
                nx,
                ny,
                fcstAt,
                baseAt,
                20,
                null,
                null,
                null,
                null,
                null,
                null,
                baseAt.plusMinutes(11))));
  }

  private long rowCount(int nx, int ny) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM weather_forecast WHERE nx = ? AND ny = ?", Long.class, nx, ny);
  }

  private long countAt(LocalDateTime fcstAt) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM weather_forecast WHERE fcst_at = ?", Long.class, fcstAt);
  }

  static final class CountingForecastClient implements ForecastClient {

    private final FakeForecastClient delegate = new FakeForecastClient();
    private final List<Grid> calls = new ArrayList<>();

    @Override
    public List<ForecastRow> fetch(int nx, int ny, LocalDateTime baseAt) {
      calls.add(new Grid(nx, ny));
      return delegate.fetch(nx, ny, baseAt);
    }

    void failFor(int nx, int ny) {
      delegate.failFor(nx, ny);
    }

    void clearFailures() {
      delegate.clearFailures();
    }
  }
}
