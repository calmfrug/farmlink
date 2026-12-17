package com.farmlink.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ForecastConverterTest {

  private static final LocalDateTime BASE_AT = LocalDateTime.of(2026, 12, 17, 2, 0);
  private static final LocalDateTime FETCHED_AT = LocalDateTime.of(2026, 12, 17, 2, 11);

  @Test
  @DisplayName("[WTH-01] 두 예보 시각의 긴 형식 응답을 변환하면 예보 시각마다 한 행이고 PCP는 글 그대로다")
  void collectsEachForecastTimeIntoOneRow() {
    List<ForecastRow> rows = new ArrayList<>();
    for (String fcstTime : List.of("0600", "0900")) {
      rows.add(new ForecastRow("TMP", at(fcstTime), "20"));
      rows.add(new ForecastRow("POP", at(fcstTime), "10"));
      rows.add(new ForecastRow("PTY", at(fcstTime), "0"));
      rows.add(new ForecastRow("SKY", at(fcstTime), "1"));
      rows.add(new ForecastRow("WSD", at(fcstTime), "2.0"));
      rows.add(new ForecastRow("PCP", at(fcstTime), "강수없음"));
      rows.add(new ForecastRow("SNO", at(fcstTime), "적설없음"));
    }

    List<WeatherForecastRow> saved = ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT);

    assertThat(saved).hasSize(2);
    WeatherForecastRow first = saved.get(0);
    assertThat(first.nx()).isEqualTo(60);
    assertThat(first.ny()).isEqualTo(127);
    assertThat(first.fcstAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 6, 0));
    assertThat(first.baseAt()).isEqualTo(BASE_AT);
    assertThat(first.fetchedAt()).isEqualTo(FETCHED_AT);
    assertThat(first.tmp()).isEqualTo(20);
    assertThat(first.pop()).isEqualTo(10);
    assertThat(first.pty()).isEqualTo(0);
    assertThat(first.sky()).isEqualTo(1);
    assertThat(first.wsd()).isEqualByComparingTo(new BigDecimal("2.0"));
    assertThat(first.pcp()).isEqualTo("강수없음");
    assertThat(first.sno()).isEqualTo("적설없음");
    assertThat(saved.get(1).fcstAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 9, 0));
  }

  @Test
  @DisplayName("[WTH-01] 응답에 요소 일부가 빠지면 빠진 컬럼은 null이다")
  void missingCategoriesBecomeNull() {
    List<ForecastRow> rows =
        List.of(
            new ForecastRow("TMP", at("0600"), "20"),
            new ForecastRow("PCP", at("0600"), "1.0mm 미만"));

    List<WeatherForecastRow> saved = ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT);

    assertThat(saved).hasSize(1);
    WeatherForecastRow row = saved.get(0);
    assertThat(row.tmp()).isEqualTo(20);
    assertThat(row.pcp()).isEqualTo("1.0mm 미만");
    assertThat(row.pop()).isNull();
    assertThat(row.pty()).isNull();
    assertThat(row.sky()).isNull();
    assertThat(row.wsd()).isNull();
    assertThat(row.sno()).isNull();
  }

  @Test
  @DisplayName("[WTH-01] 숫자 요소 900과 -900은 null이고 899와 -899는 값 그대로다")
  void missingNumericValuesBecomeNull() {
    List<ForecastRow> rows =
        List.of(
            new ForecastRow("TMP", at("0600"), "900"),
            new ForecastRow("TMP", at("0700"), "-900"),
            new ForecastRow("TMP", at("0800"), "899"),
            new ForecastRow("TMP", at("0900"), "-899"));

    List<WeatherForecastRow> saved = ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT);

    assertThat(saved).hasSize(4);
    assertThat(saved).extracting(WeatherForecastRow::tmp).containsExactly(null, null, 899, -899);
  }

  @Test
  @DisplayName("[WTH-01] POP 127은 값 그대로이고 POP 900은 null이다")
  void popBoundaryAndMissingValue() {
    List<ForecastRow> rows =
        List.of(
            new ForecastRow("POP", at("0600"), "127"), new ForecastRow("POP", at("0700"), "900"));

    List<WeatherForecastRow> saved = ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT);

    assertThat(saved).extracting(WeatherForecastRow::pop).containsExactly(127, null);
  }

  @Test
  @DisplayName("[WTH-01] POP 128이면 ForecastException이다")
  void popOverByteRangeThrows() {
    List<ForecastRow> rows = List.of(new ForecastRow("POP", at("0600"), "128"));

    Throwable thrown =
        catchThrowable(() -> ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT));

    assertThat(thrown).isInstanceOf(ForecastException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"POP", "PTY", "SKY"})
  @DisplayName("[WTH-01] POP·PTY·SKY가 128이면 ForecastException이다")
  void tinyIntOverRangeThrows(String category) {
    List<ForecastRow> rows = List.of(new ForecastRow(category, at("0600"), "128"));

    Throwable thrown =
        catchThrowable(() -> ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT));

    assertThat(thrown).isInstanceOf(ForecastException.class);
  }

  @Test
  @DisplayName("[WTH-01] 쓰는 요소가 없는 빈 목록이면 ForecastException이다")
  void emptyRowsThrows() {
    Throwable thrown =
        catchThrowable(() -> ForecastConverter.toRows(List.of(), 60, 127, BASE_AT, FETCHED_AT));

    assertThat(thrown).isInstanceOf(ForecastException.class);
  }

  @Test
  @DisplayName("[WTH-01] 쓰지 않는 TMN만 있는 목록이면 ForecastException이다")
  void onlyUnusedCategoriesThrows() {
    List<ForecastRow> rows = List.of(new ForecastRow("TMN", at("0600"), "10"));

    Throwable thrown =
        catchThrowable(() -> ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT));

    assertThat(thrown).isInstanceOf(ForecastException.class);
  }

  @Test
  @DisplayName("[WTH-01] 숫자가 아닌 TMP 값이면 ForecastException이다")
  void nonNumericTmpThrows() {
    List<ForecastRow> rows = List.of(new ForecastRow("TMP", at("0600"), "이십"));

    Throwable thrown =
        catchThrowable(() -> ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT));

    assertThat(thrown).isInstanceOf(ForecastException.class);
  }

  @Test
  @DisplayName("[WTH-01] 20자를 넘는 PCP는 ForecastException이다")
  void tooLongPcpThrows() {
    List<ForecastRow> rows = List.of(new ForecastRow("PCP", at("0600"), "가".repeat(21)));

    Throwable thrown =
        catchThrowable(() -> ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT));

    assertThat(thrown).isInstanceOf(ForecastException.class);
  }

  @Test
  @DisplayName("[WTH-01] 쓰지 않는 요소 TMN과 VEC는 버린다")
  void discardsUnusedCategories() {
    List<ForecastRow> rows =
        List.of(
            new ForecastRow("TMN", at("0600"), "10"),
            new ForecastRow("VEC", at("0600"), "270"),
            new ForecastRow("TMP", at("0600"), "20"));

    List<WeatherForecastRow> saved = ForecastConverter.toRows(rows, 60, 127, BASE_AT, FETCHED_AT);

    assertThat(saved).hasSize(1);
    assertThat(saved.get(0).tmp()).isEqualTo(20);
  }

  private static LocalDateTime at(String fcstTime) {
    return LocalDateTime.of(
        2026,
        12,
        17,
        Integer.parseInt(fcstTime.substring(0, 2)),
        Integer.parseInt(fcstTime.substring(2)));
  }
}
