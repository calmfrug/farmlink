package com.farmlink.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.domain.AlertReason;
import com.farmlink.job.dto.WeatherDay;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WeatherSummaryTest {

  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 1);
  private static final LocalTime START = LocalTime.of(8, 0);

  @Test
  @DisplayName(
      "[WTH-02] 판정 시간대 안 같은 예보 시각에 PTY가 0이 아니고 POP이 기준값 이상이면 RAIN_SNOW가 있고 바로 아래이거나 PTY가 0이거나 서로 다른 시각이면 없다")
  void rainSnowRequiresSameHourAndThresholds() {
    assertThat(alerts(hour(9, 20, 60, 1, "2.0"))).containsExactly(AlertReason.RAIN_SNOW);
    assertThat(alerts(hour(9, 20, 59, 1, "2.0"))).doesNotContain(AlertReason.RAIN_SNOW);
    assertThat(alerts(hour(9, 20, 60, 0, "2.0"))).doesNotContain(AlertReason.RAIN_SNOW);
    assertThat(alerts(hour(9, 20, 60, null, "2.0"))).doesNotContain(AlertReason.RAIN_SNOW);
    assertThat(alerts(hour(9, 20, null, 1, "2.0"))).doesNotContain(AlertReason.RAIN_SNOW);
    assertThat(alerts(hour(9, 20, 60, 0, "2.0"), hour(10, 20, 10, 1, "2.0")))
        .doesNotContain(AlertReason.RAIN_SNOW);
  }

  @Test
  @DisplayName("[WTH-02] 풍속·기온이 기준값과 기준값 바로 아래(강풍, 폭염, 한파 각각)면 기준값은 이유가 있고 바로 아래는 없다")
  void windHeatColdBoundaries() {
    assertThat(alerts(hour(9, 20, 10, 0, "9.0"))).containsExactly(AlertReason.WIND);
    assertThat(alerts(hour(9, 20, 10, 0, "8.9"))).doesNotContain(AlertReason.WIND);
    assertThat(alerts(hour(9, 33, 10, 0, "2.0"))).containsExactly(AlertReason.HEAT);
    assertThat(alerts(hour(9, 32, 10, 0, "2.0"))).doesNotContain(AlertReason.HEAT);
    assertThat(alerts(hour(9, -10, 10, 0, "2.0"))).containsExactly(AlertReason.COLD);
    assertThat(alerts(hour(9, -9, 10, 0, "2.0"))).doesNotContain(AlertReason.COLD);
  }

  @Test
  @DisplayName("[WTH-02] 시작 08:00에서 07:59 한 행뿐이면 빈 결과이고 08:00 한 행이면 이유가 있다")
  void startTimeBoundary() {
    assertThat(
            WeatherSummary.summarize(
                WORK_DATE, START, List.of(row(WORK_DATE.atTime(7, 59), 33, 10, 0, "2.0"))))
        .isEmpty();
    WeatherDay atStart =
        WeatherSummary.summarize(
                WORK_DATE, START, List.of(row(WORK_DATE.atTime(8, 0), 33, 10, 0, "2.0")))
            .orElseThrow();
    assertThat(atStart.alerts()).containsExactly(AlertReason.HEAT);
  }

  @Test
  @DisplayName("[WTH-02] 시작 08:00이면 시작 후 8시간 정각은 제외하고 직전까지 보며 시작 20:00이면 자정 전까지만 본다")
  void windowBoundaries() {
    WeatherDay lastMinute =
        WeatherSummary.summarize(
                WORK_DATE, START, List.of(row(WORK_DATE.atTime(15, 59), 33, 10, 0, "2.0")))
            .orElseThrow();
    assertThat(lastMinute.alerts()).containsExactly(AlertReason.HEAT);
    assertThat(
            WeatherSummary.summarize(
                WORK_DATE, START, List.of(row(WORK_DATE.atTime(16, 0), 33, 10, 0, "2.0"))))
        .isEmpty();

    LocalTime lateStart = LocalTime.of(20, 0);
    WeatherDay lateDay =
        WeatherSummary.summarize(
                WORK_DATE, lateStart, List.of(row(WORK_DATE.atTime(23, 59), 33, 10, 0, "2.0")))
            .orElseThrow();
    assertThat(lateDay.alerts()).containsExactly(AlertReason.HEAT);
    LocalDateTime nextMidnight = LocalDate.of(2031, 4, 2).atStartOfDay();
    assertThat(
            WeatherSummary.summarize(
                WORK_DATE, lateStart, List.of(row(nextMidnight, 33, 10, 0, "2.0"))))
        .isEmpty();
  }

  private static List<AlertReason> alerts(WeatherForecastRow... rows) {
    return WeatherSummary.summarize(WORK_DATE, START, List.of(rows)).orElseThrow().alerts();
  }

  private static WeatherForecastRow hour(
      int hour, Integer tmp, Integer pop, Integer pty, String wsd) {
    return row(WORK_DATE.atTime(hour, 0), tmp, pop, pty, wsd);
  }

  private static WeatherForecastRow row(
      LocalDateTime fcstAt, Integer tmp, Integer pop, Integer pty, String wsd) {
    return new WeatherForecastRow(
        60,
        127,
        fcstAt,
        fcstAt.minusHours(3),
        tmp,
        pop,
        pty,
        1,
        new BigDecimal(wsd),
        null,
        null,
        fcstAt);
  }
}
